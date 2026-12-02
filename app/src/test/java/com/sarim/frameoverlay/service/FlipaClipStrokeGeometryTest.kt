package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipStrokeGeometryTest {
    @Test
    fun openCurvePreservesExactEndpointsAndContinuousSegments() {
        val points = listOf(
            FlipaClipStrokePoint(0.1f, 0.2f),
            FlipaClipStrokePoint(0.3f, 0.8f),
            FlipaClipStrokePoint(0.7f, 0.4f),
            FlipaClipStrokePoint(0.9f, 0.2f)
        )
        val geometry = FlipaClipStrokeGeometryBuilder.build(points)
        assertFalse(geometry.isClosed)
        assertEquals(points.first(), geometry.startPoint)
        assertEquals(points.last(), geometry.endPoint)
        assertEquals(points.size - 1, geometry.segments.size)
        for (index in 0 until geometry.segments.lastIndex) {
            assertEquals(geometry.segments[index].end, geometry.segments[index + 1].start)
        }
    }

    @Test
    fun closedContourReturnsToStartAndRetainsSealOverlap() {
        val points = listOf(
            FlipaClipStrokePoint(0.1f, 0.1f),
            FlipaClipStrokePoint(0.9f, 0.1f),
            FlipaClipStrokePoint(0.9f, 0.9f),
            FlipaClipStrokePoint(0.1f, 0.1f)
        )
        val geometry = FlipaClipStrokeGeometryBuilder.build(points)
        assertTrue(geometry.isClosed)
        assertEquals(3, geometry.segments.size)
        assertEquals(geometry.startPoint, geometry.endPoint)
        assertNotNull(geometry.sealPoint)
        assertEquals(0.3f, geometry.sealPoint!!.x, 0.001f)
        assertEquals(0.1f, geometry.sealPoint.y, 0.001f)
    }

    @Test
    fun twoPointStrokeStaysStraightAndRepeatedPointStrokeIsSkipped() {
        val geometry = FlipaClipStrokeGeometryBuilder.build(
            listOf(FlipaClipStrokePoint(0.1f, 0.1f), FlipaClipStrokePoint(0.9f, 0.9f))
        )
        assertEquals(1, geometry.segments.size)
        val segment = geometry.segments.single()
        val dx = segment.end.x - segment.start.x
        val dy = segment.end.y - segment.start.y
        val cross1 = dx * (segment.control1.y - segment.start.y) - dy * (segment.control1.x - segment.start.x)
        val cross2 = dx * (segment.control2.y - segment.start.y) - dy * (segment.control2.x - segment.start.x)
        assertEquals(0f, cross1, 0.0001f)
        assertEquals(0f, cross2, 0.0001f)

        val repeated = FlipaClipStrokeGeometryBuilder.build(
            listOf(FlipaClipStrokePoint(0.5f, 0.5f), FlipaClipStrokePoint(0.5f, 0.5f))
        )
        assertTrue(repeated.segments.isEmpty())
    }

    @Test
    fun curveControlsAreClampedToCanvasBounds() {
        val geometry = FlipaClipStrokeGeometryBuilder.build(
            listOf(
                FlipaClipStrokePoint(0f, 0.05f),
                FlipaClipStrokePoint(0.02f, 0.95f),
                FlipaClipStrokePoint(0f, 1f),
                FlipaClipStrokePoint(0.1f, 0.1f)
            )
        )
        geometry.segments.forEach { segment ->
            listOf(segment.start, segment.control1, segment.control2, segment.end).forEach { point ->
                assertTrue(point.x in 0f..1f)
                assertTrue(point.y in 0f..1f)
            }
        }
    }

    @Test
    fun strokeTimingAccountsForPathLengthAndSpeedScale() {
        val shortGeometry = FlipaClipStrokeGeometryBuilder.build(
            listOf(FlipaClipStrokePoint(0.1f, 0.1f), FlipaClipStrokePoint(0.15f, 0.15f))
        )
        val longGeometry = FlipaClipStrokeGeometryBuilder.build(
            listOf(FlipaClipStrokePoint(0.1f, 0.1f), FlipaClipStrokePoint(0.9f, 0.9f))
        )
        val shortMs = FlipaClipStrokeTiming.durationMs(shortGeometry, 1000f, 1000f, 200L, 1f)
        val longMs = FlipaClipStrokeTiming.durationMs(longGeometry, 1000f, 1000f, 200L, 1f)
        val fasterMs = FlipaClipStrokeTiming.durationMs(longGeometry, 1000f, 1000f, 200L, 2f)
        val slowerMs = FlipaClipStrokeTiming.durationMs(longGeometry, 1000f, 1000f, 200L, 0.5f)
        assertTrue(longMs > shortMs)
        assertTrue(fasterMs < longMs)
        assertTrue(slowerMs > longMs)
        assertTrue(slowerMs <= FlipaClipStrokeTiming.MAX_DURATION_MS)
        assertTrue(shortMs >= FlipaClipStrokeTiming.MIN_DURATION_MS)
    }
}
