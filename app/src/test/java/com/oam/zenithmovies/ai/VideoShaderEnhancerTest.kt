package com.oam.zenithmovies.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoShaderEnhancerTest {

    @Test
    fun `sharpen and ambilight preset levels resolve defaults safely`() {
        assertEquals(VideoSharpenLevel.BALANCED, VideoSharpenLevel.fromId(null))
        assertEquals(VideoSharpenLevel.CRISP, VideoSharpenLevel.fromId("crisp"))
        assertEquals(CinemaAmbilightLevel.CINEMA, CinemaAmbilightLevel.fromId(null))
        assertEquals(CinemaAmbilightLevel.VIVID, CinemaAmbilightLevel.fromId("VIVID"))
    }

    @Test
    fun `shader sources contain required CAS uniforms`() {
        assertTrue(VideoShaderMath.CAS_AGSL_SHADER.contains("uniform shader uInput"))
        assertTrue(VideoShaderMath.CAS_AGSL_SHADER.contains("uniform float uSharpness"))
        assertTrue(VideoShaderMath.CAS_GL_FRAGMENT_SHADER.contains("uniform sampler2D uTexSampler"))
        assertTrue(VideoShaderMath.CAS_GL_FRAGMENT_SHADER.contains("uniform vec2 uTexelSize"))
    }

    @Test
    fun `extractAmbilightEdges skips black letterbox bars and extracts active scene color`() {
        val w = 8
        val h = 8
        val pixels = IntArray(w * h)
        val black = 0xFF000000.toInt()
        val warmRed = 0xFFE03020.toInt()
        val coolBlue = 0xFF2060E0.toInt()

        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = when {
                    y <= 1 || y >= 6 -> black // hardcoded top & bottom letterbox bars
                    y <= 3 -> warmRed
                    else -> coolBlue
                }
            }
        }

        val edges = VideoShaderMath.extractAmbilightEdges(pixels, w, h, saturationBoost = 1.3f)
        assertFalse(edges.isDark)
        val topRed = (edges.topArgb ushr 16) and 0xFF
        val topBlue = edges.topArgb and 0xFF
        val botRed = (edges.bottomArgb ushr 16) and 0xFF
        val botBlue = edges.bottomArgb and 0xFF

        assertTrue("Expected warm top edge > blue ($topRed vs $topBlue)", topRed > topBlue)
        assertTrue("Expected cool bottom edge > red ($botBlue vs $botRed)", botBlue > botRed)
    }

    @Test
    fun `smoothAmbilightEdges blends smoothly toward target color`() {
        val start = AmbilightEdgeColors(
            topArgb = 0xFF000000.toInt(),
            bottomArgb = 0xFF000000.toInt(),
            leftArgb = 0xFF000000.toInt(),
            rightArgb = 0xFF000000.toInt()
        )
        val target = AmbilightEdgeColors(
            topArgb = 0xFFFFFFFF.toInt(),
            bottomArgb = 0xFFFFFFFF.toInt(),
            leftArgb = 0xFFFFFFFF.toInt(),
            rightArgb = 0xFFFFFFFF.toInt()
        )
        val smoothed = VideoShaderMath.smoothAmbilightEdges(start, target, alpha = 0.25f)
        val red = (smoothed.topArgb ushr 16) and 0xFF
        assertTrue("Expected smoothed channel around 64, got $red", red in 58..70)
    }
}
