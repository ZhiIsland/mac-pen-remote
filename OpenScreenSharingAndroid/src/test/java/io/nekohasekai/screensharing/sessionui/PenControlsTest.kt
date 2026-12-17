package io.nekohasekai.screensharing.sessionui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PenControlsTest {
    @Test fun precisionUsesOneFifthOfTravel() {
        val motion = PrecisionMotion()
        val cursor = Offset(100f, 80f)
        assertEquals(cursor, motion.move(Offset(40f, 50f), cursor))
        assertEquals(Offset(102f, 76f), motion.move(Offset(50f, 30f), cursor))
    }

    @Test fun reentryPreservesTarget() {
        val motion = PrecisionMotion()
        motion.move(Offset.Zero, Offset.Zero)
        motion.reset()
        val target = Offset(300f, 500f)
        assertEquals(target, motion.move(Offset(900f, 100f), target))
    }

    @Test fun radialTargetsDoNotOverlap() {
        for (count in 1..6) {
            val points = ringCenters(Offset.Zero, 112f, count)
            assertEquals(count + 1, points.size)
            assertEquals(Offset.Zero, points.last())
            points.forEachIndexed { i, point ->
                for (j in 0 until i) assertTrue((points[j] - point).getDistance() > 106f)
            }
        }
    }

    @Test fun customLoupeMagnificationIsBounded() {
        val area = Rect(0f, 0f, 600f, 600f)
        for (scale in listOf(0.1f, 1.5f, 4f, 10f)) {
            val spot = StylusLoupeGeometry.spot(area, area, area.center, 1f, scale)!!
            assertEquals(scale.coerceIn(1.5f, 5f), spot.magnification, 0.001f)
        }
    }

    @Test fun swipeRequiresHorizontalTravelAndWraps() {
        assertEquals(null, adjacentDisplay(0, 1, -180f, 1f))
        assertEquals(null, adjacentDisplay(0, 2, 20f, 1f))
        assertEquals(null, adjacentDisplay(0, 2, 100f, 100f))
        assertEquals(2, adjacentDisplay(0, 3, 90f, 5f))
        assertEquals(0, adjacentDisplay(2, 3, -90f, 5f))
        assertEquals(0, adjacentDisplay(-1, 3, -90f, 5f))
    }

    @Test fun calibrationRejectsNoiseAndInsufficientSeparation() {
        assertEquals(null, PenCalibration.stroke(listOf(Float.NaN, 0.2f)))
        assertEquals(0.25f, PenCalibration.stroke(listOf(0f, .1f, .2f, .2f, .25f, .99f))!!, .001f)
        assertTrue(!PenCalibration.usable(.55f, .57f))
        assertEquals(.5f, PenCalibration.normalize(.5f, .2f, .8f), .001f)
        assertEquals(0f, PenCalibration.normalize(.1f, .2f, .8f))
        assertEquals(1f, PenCalibration.normalize(.9f, .2f, .8f))
    }
}
