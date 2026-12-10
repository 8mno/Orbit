package app.orbit.android.link

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoMathTest {
    @Test
    fun smallPicturesAreNotShrunk() {
        assertEquals(1, PhotoMath.sampleSize(200, 200, 256))
        assertEquals(1, PhotoMath.sampleSize(511, 4000, 256))
    }

    @Test
    fun largePicturesKeepBothSidesAtLeastTheTarget() {
        assertEquals(8, PhotoMath.sampleSize(4000, 3000, 256))
        assertEquals(4, PhotoMath.sampleSize(1200, 1200, 256))
        assertEquals(4, PhotoMath.sampleSize(4608, 1100, 256))
    }

    @Test
    fun theShortSideDecidesTheSampleSize() {
        assertEquals(1, PhotoMath.sampleSize(9000, 300, 256))
        assertEquals(32, PhotoMath.sampleSize(9000, 9000, 256))
    }
}
