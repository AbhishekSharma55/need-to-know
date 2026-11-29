package app.needtoknow.core

import java.io.File
import java.io.IOException

/** Each shared summary gets its own file so a previously granted URI keeps its original contents. */
fun writeSummaryFile(directory: File, html: String): File {
    directory.mkdirs()
    val output = File.createTempFile("need-to-know-summary-", ".html", directory)
    try {
        output.writeText(html)
        return output
    } catch (error: IOException) {
        output.delete()
        throw error
    }
}
