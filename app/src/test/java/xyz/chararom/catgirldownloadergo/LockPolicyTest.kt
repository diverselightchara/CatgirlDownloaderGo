package xyz.chararom.catgirldownloadergo
import org.junit.Assert.*
import org.junit.Test
class LockPolicyTest {
    @Test fun coldStartAndDisabled() {
        assertTrue(LockPolicy.shouldLock(true, false, null, 100, 30000))
        assertFalse(LockPolicy.shouldLock(false, false, null, 100, 0))
        assertFalse(LockPolicy.shouldLock(true, true, null, 100, 0))
    }
    @Test fun boundariesAndMonotonicReset() {
        for (timeout in LockPolicy.timeouts) {
            assertTrue(LockPolicy.shouldLock(true, true, 1000, 1000 + timeout, timeout))
            if (timeout > 0) assertFalse(LockPolicy.shouldLock(true, true, 1000, 999 + timeout, timeout))
        }
        assertTrue(LockPolicy.shouldLock(true, true, 1000, 999, 30000))
    }
}
