package me.uk.phi.weartok.ui

import org.junit.Assert.*
import org.junit.Test

class PlayerInputTest {
    @Test fun rapidNearbyTapsOnly() {
        val sequence=TapSequence()
        fun tap(t:Long,x:Float=0f)=sequence.tap(t,x,0f,50f)
        assertEquals(1,tap(1))
        assertEquals(2,tap(180))
        assertEquals(3,tap(380))
        assertEquals(1,tap(400))
        assertEquals(1,tap(800))
        assertEquals(1,tap(850,60f))
        sequence.reset()
        assertEquals(1,tap(870,60f))
    }

    @Test fun seekClockwiseAndClampAcrossSeam() {
        assertEquals(0f,ringPosition(0f,-1f),.001f)
        assertEquals(.25f,ringPosition(1f,0f),.001f)
        assertEquals(.5f,ringPosition(0f,1f),.001f)
        assertEquals(.75f,ringPosition(-1f,0f),.001f)
        assertEquals(1f,ringPosition(.01f,-1f,.99f),.001f)
        assertEquals(0f,ringPosition(-.01f,-1f,.02f),.001f)
    }

    @Test fun thresholdDependsOnSpeedInBothDirections() {
        for (direction in listOf(1,-1)) {
            assertEquals(0,PageMotion.commit(.33f*direction,0f))
            assertEquals(direction,PageMotion.commit(.34f*direction,0f))
            assertEquals(direction,PageMotion.commit(.15f*direction,3f*direction))
            assertEquals(0,PageMotion.commit(.15f*direction,-3f*direction))
            assertEquals(0,PageMotion.commit(.10f*direction,8f*direction))
            assertTrue(kotlin.math.abs(PageMotion.resisted(2f*direction)) < .17f)
        }
    }

    @Test fun slowAndFastTurnsHaveDifferentCommitDistances() {
        for (direction in listOf(-1f,1f)) {
            val slow=CrownMotion()
            val fast=CrownMotion()
            for (i in 0..1) {
                slow.turn(direction,1000+i*140L)
                fast.turn(direction,1000+i*20L)
            }
            assertEquals(0,PageMotion.commit(slow.offset,slow.velocity))
            assertEquals(direction.toInt(),PageMotion.commit(fast.offset,fast.velocity))
        }
    }

    @Test fun onlyOneSkipPerContinuousSpin() {
        val crown=CrownMotion()
        assertTrue(crown.turn(1f,1000))
        assertEquals(0,PageMotion.commit(crown.offset,crown.velocity))
        crown.lock()
        for (n in 1..20) assertFalse(crown.turn(5f,1000L+n*100L))
        assertTrue(crown.turn(-1f,3400))
        assertEquals(-.10f,crown.offset,.001f)
    }

    @Test fun partialTurnsCanBeReversedOrCancelled() {
        val crown=CrownMotion()
        crown.turn(-2f,1000)
        crown.turn(2f,1060)
        assertEquals(0f,crown.offset,0f)
        crown.turn(-2f,1100)
        crown.reset()
        assertEquals(0f,crown.offset,0f)
    }

    @Test fun crownGainIsBounded() {
        val volume=PlaybackVolume()
        assertFalse(volume.audible)
        volume.turn(5f)
        assertEquals(30,volume.percent)
        volume.turn(60f)
        assertEquals(1f,volume.gain,0f)
        volume.turn(-60f)
        assertFalse(volume.audible)
    }

    @Test fun speedRestoresExactlyOnceAndCancelledHoldsNeverStart() {
        var pending:Runnable?=null
        val speeds=mutableListOf<Int>()
        val hold=SpeedHold({ task,delay -> pending=task;assertEquals(430L,delay) },
            { if (pending===it) pending=null },{ speeds.add(2); true },{ speeds.add(1) })
        hold.arm()
        val stale=pending!!
        hold.cancel()
        assertNull(pending)
        stale.run()
        assertTrue(speeds.isEmpty())
        hold.arm()
        pending!!.run()
        assertTrue(hold.active)
        hold.cancel()
        hold.cancel()
        assertFalse(hold.active)
        assertEquals(listOf(2,1),speeds)
    }

    @Test fun detailsTrackLeftSwipesAndReleaseByDistanceOrVelocity() {
        assertFalse(DetailsSwipe.starts(-5f,0f,10))
        assertFalse(DetailsSwipe.starts(80f,0f,10))
        assertFalse(DetailsSwipe.starts(-40f,60f,10))
        assertTrue(DetailsSwipe.starts(-40f,10f,10))
        assertFalse(DetailsSwipe.opens(.07f,4f))
        assertFalse(DetailsSwipe.opens(.15f,0f))
        assertTrue(DetailsSwipe.opens(.15f,2f))
        assertTrue(DetailsSwipe.opens(.25f,0f))
        assertFalse(DetailsSwipe.opens(.25f,-2f))
    }
}
