package com.convertapity.app

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Runs the target-size planner against a real desktop ffmpeg (skipped when none is installed),
 * repeating the same encode / measure / tighten loop as Converter.
 */
class SqueezeTest {
    companion object {
        private val ffmpeg = listOf("/usr/bin/ffmpeg", "/usr/local/bin/ffmpeg").firstOrNull { File(it).canExecute() }
        private val dir = File(System.getProperty("java.io.tmpdir"), "squeeze-test").apply { mkdirs() }
        private val video = File(dir, "in.mp4")
        private const val DURATION_MS = 20_000L

        @BeforeClass @JvmStatic fun makeInput() {
            if (ffmpeg == null || video.exists()) return
            exec(listOf("-y", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
                "-t", "20", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", video.absolutePath))
        }

        private fun exec(args: List<String>): Boolean {
            val p = ProcessBuilder(listOf(ffmpeg!!, "-hide_banner", "-loglevel", "error", "-nostdin") + args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            val ok = p.waitFor() == 0
            if (!ok) println("ffmpeg failed: ${args.joinToString(" ")}\n$out")
            return ok
        }
    }

    private fun squeeze(format: OutputFormat, targetKb: Int, o: Options = Options()): Long {
        assumeTrue("no ffmpeg", ffmpeg != null)
        val opts = o.copy(targetSize = true, targetKb = targetKb)
        val target = targetKb * 1024L
        val out = File(dir, "out_${format.name}_$targetKb.${format.ext}")
        var best = Long.MAX_VALUE
        var q = Squeeze.plan(format, target, DURATION_MS, opts)
        for (attempt in 1..6) {
            if (!exec(CommandBuilder.build(video.absolutePath, out.absolutePath, format, opts, q))) break
            best = minOf(best, out.length())
            println("$format → ${targetKb}KB · try $attempt: ${out.length()} bytes  $q")
            if (out.length() <= target) break
            val next = q.tighter(format, out.length(), target, DURATION_MS, opts)
            if (next == q) break
            q = next
        }
        println("$format target ${targetKb}KB: best $best bytes ${if (best <= target) "OK" else "OVER"}")
        return best
    }

    private fun assertFits(format: OutputFormat, kb: Int) {
        val best = squeeze(format, kb)
        assert(best <= kb * 1024L) { "$format didn't fit in $kb KB: $best bytes" }
    }

    @Test fun mp4_8mb() = assertFits(OutputFormat.MP4, 8 * 1024)
    @Test fun mp4_1mb() = assertFits(OutputFormat.MP4, 1024)
    @Test fun mp4_100kb() = assertFits(OutputFormat.MP4, 100)
    @Test fun webm_100kb() = assertFits(OutputFormat.WEBM, 100)
    @Test fun mp3_50kb() = assertFits(OutputFormat.MP3, 50)
    @Test fun ogg_10kb() = assertFits(OutputFormat.OGG, 10)
    @Test fun ogg_2kb() = assertFits(OutputFormat.OGG, 2)
    @Test fun mp4_10kb() = assertFits(OutputFormat.MP4, 10)
    @Test fun gif_200kb() = assertFits(OutputFormat.GIF, 200)
    @Test fun jpg_1kb() = assertFits(OutputFormat.JPG, 1)
    @Test fun webp_1kb() = assertFits(OutputFormat.WEBP, 1)
    @Test fun png_1kb() = assertFits(OutputFormat.PNG, 1)
    @Test fun wav_200kb() = assertFits(OutputFormat.WAV, 200)
    // Extreme ones: just report how close we get (container overhead makes 1 KB impossible for a 20 s video)
    @Test fun extremes() {
        squeeze(OutputFormat.MP4, 1); squeeze(OutputFormat.MP4, 10); squeeze(OutputFormat.MP3, 1); squeeze(OutputFormat.OGG, 1)
    }

    @Test fun splitArgs() {
        assertEquals(listOf("-ss", "5", "-vf", "scale=2:2,fps=1", "-metadata", "title=My clip"),
            CommandBuilder.splitArgs("""-ss 5  -vf scale=2:2,fps=1 -metadata "title=My clip""""))
    }
}
