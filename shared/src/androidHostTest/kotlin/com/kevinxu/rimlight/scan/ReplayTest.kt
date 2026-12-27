package com.kevinxu.rimlight.scan

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.measureTimedValue

/**
 * Reads real photos and compares the results with those of the prototype in Python. The photos are not part of the
 * project: `SCAN_PHOTOS` has to name a folder with them as raw pixels, `expected.json` and `titles.json`.
 */
class ReplayTest {
    @Test
    fun readsWhatThePrototypeReads() = runBlocking {
        val root = File(System.getenv("SCAN_PHOTOS") ?: return@runBlocking)
        val files = File("src/commonMain/composeResources/files")
        val titles = Json.parseToJsonElement(File(root, "titles.json").readText()).jsonArray.map { it.jsonPrimitive.content }
        val (reader, setup) = measureTimedValue {
            PageReader(File(files, "scan_marks.bin").readBytes(), File(files, "scan_weights.bin").readBytes(), File(files, "scan_characters.txt").readText(), titles)
        }
        val different = ArrayList<String>()
        val times = ArrayList<Long>()
        var farthest = 0.0
        val pages = Json.parseToJsonElement(File(root, "expected.json").readText()).jsonArray.map { it.jsonObject }
        for (page in pages) {
            val name = page.getValue("name").jsonPrimitive.content
            val photo = photo(File(root, "$name.raw"))
            val (read, time) = measureTimedValue { reader.read(photo) }
            times += time.inWholeMilliseconds
            fun score(o: JsonObject) = Score(
                o.getValue("rate").jsonPrimitive.contentOrNull?.replace(".", "")?.toInt(),
                o.getValue("dx").jsonPrimitive.intOrNull,
            )
            val tracks = page.getValue("rows").jsonArray.map { row ->
                if (row is JsonNull) null else ReadTrack(score(row.jsonObject), row.jsonObject.getValue("title").jsonPrimitive.contentOrNull)
            }
            val total = score(page.getValue("summary").jsonObject)
            if (read == null || read.tracks != tracks || read.total != total) {
                different += "$name\n      expected $tracks $total\n      but read ${read?.tracks} ${read?.total}"
            }
            read?.corners?.zip(page.getValue("quad").jsonArray)?.forEach { (corner, expected) ->
                val (x, y) = expected.jsonArray.map { it.jsonPrimitive.double }
                // On a panel that is as wide as a phone's screen.
                val size = hypot(read.corners[1].first - read.corners[0].first, read.corners[1].second - read.corners[0].second)
                farthest = maxOf(farthest, hypot(corner.first - x, corner.second - y) / size * 1000)
            }
        }
        println("${pages.size - different.size} of ${pages.size} the same. Setup $setup, photos ${times.sorted()[times.size / 2]} ms, at most ${times.max()} ms. Corners at most $farthest thousandths of the width away.")
        different.forEach(::println)
        assertTrue(different.size <= 1, "${different.size} are different")
    }

    private fun photo(file: File): Picture {
        val buffer = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val picture = Picture(buffer.getInt(), buffer.getInt())
        buffer.asIntBuffer().get(picture.pixels)
        return picture
    }
}
