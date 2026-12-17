package com.retail.shelf

import com.retail.shelf.data.vision.FramePreprocessor
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class FramePreprocessorTest {

    @Test
    fun `mapBoxToBounds handles both normalized 0-1 and pixel 0-640 coordinates`() {
        // Portrait 480x640 letterboxed into 640x640 -> scale=1.0, padX=80, padY=0
        val meta = FramePreprocessor.LetterboxMeta(
            scale = 1.0f,
            padX = 80f,
            padY = 0f,
            srcWidth = 480,
            srcHeight = 640,
        )

        // Normalized [0, 1]: x=[0.25..0.75] -> model [160..480] -> src [80..400]
        // Normalized y=[0.25..0.75] -> model [160..480] -> src [160..480]
        val fromNormalized = FramePreprocessor.mapBoxToBounds(
            x1 = 0.25f,
            y1 = 0.25f,
            x2 = 0.75f,
            y2 = 0.75f,
            meta = meta,
            inputSize = 640,
        )
        assertArrayEquals(intArrayOf(80, 160, 400, 480), fromNormalized)

        // Pixel [0, 640]: model [160, 160, 480, 480] -> src [80, 160, 400, 480]
        val fromPixels = FramePreprocessor.mapBoxToBounds(
            x1 = 160f,
            y1 = 160f,
            x2 = 480f,
            y2 = 480f,
            meta = meta,
            inputSize = 640,
        )
        assertArrayEquals(intArrayOf(80, 160, 400, 480), fromPixels)
    }
}
