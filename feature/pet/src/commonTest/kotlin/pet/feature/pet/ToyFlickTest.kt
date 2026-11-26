package pet.feature.pet

import pet.domain.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ToyFlickTest {
    private val flick = ToyFlick()

    @Test
    fun aSwingBecomesVelocity() {
        flick.start(Point(0.0, 0.0), 0)
        flick.move(Point(50.0, 0.0), 50)
        assertEquals(Point(1000.0, 0.0), flick.release(Point(100.0, 0.0), 100))
    }

    @Test
    fun aClickOrAStillReleaseHasNone() {
        flick.start(Point(0.0, 0.0), 0)
        assertNull(flick.release(Point(0.0, 0.0), 80))
        flick.start(Point(0.0, 0.0), 0)
        flick.move(Point(300.0, 0.0), 50)
        assertNull(flick.release(Point(300.0, 0.0), 500))
    }
}
