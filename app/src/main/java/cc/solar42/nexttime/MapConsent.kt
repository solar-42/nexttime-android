package cc.solar42.nexttime

import java.io.File

// Local to this installation, never included in .nexttime files. Bump for material notice changes.
internal class MapConsent(private val file: File) {
    private val notice = "amap-venues-v1"
    fun granted() = runCatching { file.isFile && file.readText() == notice }.getOrDefault(false)
    fun accept() {
        file.writeText(notice)
        check(granted())
    }
    fun clear() { check(file.delete() || !file.exists()) }
}
