import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Hard rules 5 and 6 of CLAUDE.md, checked against the merged manifest of every build (INF-05, INF-06):
 * no INTERNET permission, allowBackup="false", and data-extraction rules that exclude cloud backup.
 */
object ManifestPolicy {
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

    /** Permissions that must never be in the merged manifest. */
    val FORBIDDEN_PERMISSIONS = setOf("android.permission.INTERNET")

    private val REQUIRED_CLOUD_EXCLUDES = setOf("root", "file", "database", "sharedpref", "external")

    /** Returns every violation found in [manifestXml]; empty means the manifest is compliant. */
    fun checkManifest(manifestXml: String): List<String> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(manifestXml.byteInputStream())
        val problems = mutableListOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val name = (nodes.item(i) as Element).getAttributeNS(ANDROID_NS, "name")
                if (name in FORBIDDEN_PERMISSIONS) {
                    problems += "Merged manifest requests $name ($tag). The app must stay offline: remove it with tools:node=\"remove\" and note it in DEPENDENCIES.md."
                }
            }
        }
        val app = doc.getElementsByTagName("application").item(0) as? Element
        if (app == null) {
            problems += "Merged manifest has no <application> element."
        } else {
            if (app.getAttributeNS(ANDROID_NS, "allowBackup") != "false") {
                problems += "android:allowBackup must be \"false\" (found \"${app.getAttributeNS(ANDROID_NS, "allowBackup")}\")."
            }
            if (app.getAttributeNS(ANDROID_NS, "dataExtractionRules").isBlank()) {
                problems += "android:dataExtractionRules is missing; cloud backup must be excluded."
            }
        }
        return problems
    }

    /** Checks that the data-extraction rules exclude every domain from cloud backup. */
    fun checkDataExtractionRules(rulesXml: String): List<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(rulesXml.byteInputStream())
        val cloud = doc.getElementsByTagName("cloud-backup").item(0) as? Element
            ?: return listOf("data_extraction_rules.xml has no <cloud-backup> section.")
        val includes = cloud.getElementsByTagName("include")
        if (includes.length > 0) return listOf("<cloud-backup> must not include anything.")
        val excluded = (0 until cloud.getElementsByTagName("exclude").length)
            .map { cloud.getElementsByTagName("exclude").item(it) as Element }
            .filter { it.getAttribute("path") == "." }
            .map { it.getAttribute("domain") }
            .toSet()
        val missing = REQUIRED_CLOUD_EXCLUDES - excluded
        return if (missing.isEmpty()) emptyList() else listOf("<cloud-backup> does not exclude domains: ${missing.sorted()}.")
    }

    fun verify(manifest: File, rules: File): List<String> =
        checkManifest(manifest.readText()) + checkDataExtractionRules(rules.readText())
}
