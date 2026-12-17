package ai.hermes.bridge

import org.junit.Assert.*
import org.junit.Test

class RelayCommandTest {
    @Test fun earlyCancelPreventsALateApproval() {
        val cmd = RelayCommand("one")
        cmd.cancel("one")
        var denied = false
        cmd.onReview { denied = true }
        assertTrue(denied)
        assertFalse(cmd.beginDispatch())
    }

    @Test fun onlyTheExactIdCanDismissAPendingReview() {
        val cmd = RelayCommand(17)
        var denials = 0
        cmd.onReview { denials++ }
        cmd.cancel("17")
        cmd.cancel(null)
        cmd.cancel(18)
        assertEquals(0, denials)
        cmd.cancel(17)
        cmd.cancel(17)
        assertEquals(1, denials)
        assertFalse(cmd.beginDispatch())
    }

    @Test fun closingTheSocketWithdrawsTheReview() {
        val cmd = RelayCommand("old")
        var denied = false
        cmd.onReview { denied = true }
        cmd.cancel()
        assertTrue(denied)
        assertFalse(cmd.beginDispatch())
        assertTrue(RelayCommand("old").beginDispatch())
    }

    @Test fun lateCancelCannotUndoOrRepeatADispatchedCommand() {
        val cmd = RelayCommand("sent")
        cmd.onReview { fail("Already dispatched") }
        assertTrue(cmd.beginDispatch())
        cmd.cancel("sent")
        assertFalse(cmd.beginDispatch())
    }
}
