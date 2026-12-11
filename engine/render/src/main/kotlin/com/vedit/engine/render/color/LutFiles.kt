package com.vedit.engine.render.color

import com.vedit.core.model.color.CubeLut
import com.vedit.core.model.color.LutFormatException
import java.io.File
import java.io.IOException

/** Reads LUTs from the app's LUT library (COL-06): `<id>.cube` files in [dir]. */
object LutFiles {
    /** LUT [id] from [dir]; a missing or damaged file throws with the reason the owner sees. */
    fun read(dir: File?, id: String): CubeLut {
        dir ?: throw IllegalStateException("The LUT library isn't available here.")
        val file = File(dir, "$id.cube")
        if (!file.isFile) throw IllegalStateException("Its LUT is missing from the app's LUT library. Import the .cube file again, or remove the LUT.")
        return try {
            CubeLut.parse(file.readText())
        } catch (e: LutFormatException) {
            throw IllegalStateException("Its LUT can't be read: ${e.message}")
        } catch (e: IOException) {
            throw IllegalStateException("Its LUT can't be read: ${e.message}")
        }
    }
}
