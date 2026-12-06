import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestPolicyTest {
    private fun manifest(permissions: String, app: String = """android:allowBackup="false" android:dataExtractionRules="@xml/r"""") = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="x">
            $permissions
            <application $app />
        </manifest>
    """.trimIndent()

    @Test fun compliantManifestPasses() {
        assertEquals(emptyList<String>(), ManifestPolicy.checkManifest(manifest("""<uses-permission android:name="android.permission.WAKE_LOCK"/>""")))
    }

    @Test fun internetPermissionFails() {
        val problems = ManifestPolicy.checkManifest(manifest("""<uses-permission android:name="android.permission.INTERNET"/>"""))
        assertEquals(1, problems.size)
        assertTrue(problems[0].contains("android.permission.INTERNET"))
        assertTrue(ManifestPolicy.checkManifest(manifest("""<uses-permission-sdk-23 android:name="android.permission.INTERNET"/>""")).isNotEmpty())
    }

    @Test fun backupMustBeOff() {
        assertTrue(ManifestPolicy.checkManifest(manifest("", """android:allowBackup="true" android:dataExtractionRules="@xml/r"""")).isNotEmpty())
        assertTrue(ManifestPolicy.checkManifest(manifest("", """android:allowBackup="false"""")).isNotEmpty())
    }

    @Test fun rulesMustExcludeEverythingFromCloud() {
        val good = """<data-extraction-rules><cloud-backup>
            <exclude domain="root" path="."/><exclude domain="file" path="."/><exclude domain="database" path="."/>
            <exclude domain="sharedpref" path="."/><exclude domain="external" path="."/></cloud-backup></data-extraction-rules>"""
        assertEquals(emptyList<String>(), ManifestPolicy.checkDataExtractionRules(good))
        val partial = """<data-extraction-rules><cloud-backup><exclude domain="file" path="."/></cloud-backup></data-extraction-rules>"""
        assertTrue(ManifestPolicy.checkDataExtractionRules(partial).isNotEmpty())
        assertTrue(ManifestPolicy.checkDataExtractionRules("<data-extraction-rules/>").isNotEmpty())
    }
}
