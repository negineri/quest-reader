package io.github.negineri.questreader.immersive

import org.junit.Assert.assertEquals
import org.junit.Test

class CurvedPanelGeometryTest {

    @Test
    fun widthIsArcLengthAndHeightKeepsAspect() {
        val g = CurvedPanelGeometry(angleDegrees = 90f, distance = 2f)
        assertEquals(Math.PI.toFloat(), g.width, 1e-4f)
        assertEquals(g.width / CurvedPanelGeometry.ASPECT, g.height, 1e-4f)
    }

    @Test
    fun distanceKeepsApparentSize() {
        val near = CurvedPanelGeometry(100f, 1f)
        val far = CurvedPanelGeometry(100f, 2.5f)
        assertEquals(near.verticalAngleDegrees, far.verticalAngleDegrees, 1e-3f)
        assertEquals(near.width * 2.5f, far.width, 1e-4f)
    }

    @Test
    fun radiusIsLargerThanDistanceForAGentlerCurve() {
        val g = CurvedPanelGeometry(100f, 2f)
        assertEquals(2f * CurvedPanelGeometry.CURVE_RATIO, g.radius, 1e-4f)
        assertEquals(g.radius - 2f, g.axisOffset, 1e-4f)
    }

    @Test
    fun clampsToLimits() {
        assertEquals(CurvedPanelGeometry(160f, 0.8f), CurvedPanelGeometry(500f, 0.1f).clamped())
    }
}
