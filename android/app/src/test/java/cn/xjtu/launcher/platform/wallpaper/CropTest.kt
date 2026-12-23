package cn.xjtu.launcher.platform.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropTest {
    @Test fun squareAvatarUsesShorterSide() {
        for ((w,h) in listOf(1280 to 960, 960 to 1280)) {
            val result = cropSize(w,h,1f,2f)
            assertEquals(480,result.width)
            assertEquals(480,result.height)
        }
    }
    @Test fun wallpaperPreservesViewportAndBounds() {
        for (ratio in listOf(9f/19, 19f/9, 1f)) for (zoom in listOf(1f,1.5f,5f)) {
            val result = cropSize(1920,1080,ratio,zoom)
            assertTrue(result.width in 1..1920 && result.height in 1..1080)
            assertEquals(ratio,result.width.toFloat()/result.height,.02f)
        }
    }
}
