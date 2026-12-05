package id.receiptly.app

import id.receiptly.app.WorkspaceMediaAction.CAPTURE
import id.receiptly.app.WorkspaceMediaAction.GALLERY
import id.receiptly.app.WorkspaceMediaAction.PERMISSION
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceMediaRequestsTest {
    @Test
    fun savedWorkspaceRestoresOnlyForMatchingOwner() {
        assertTrue(matchesWorkspaceOwner("accountA", "accountA"))
        assertFalse(matchesWorkspaceOwner("accountA", "accountB"))
        assertFalse(matchesWorkspaceOwner("accountA", null))
        assertFalse(matchesWorkspaceOwner(null, null))
    }

    @Test
    fun unrelatedCallbackKeepsPendingGalleryRequest() {
        val requests = WorkspaceMediaRequests()
        assertTrue(requests.begin(GALLERY, "accountA"))
        assertFalse(requests.consume(CAPTURE, "accountA"))
        assertTrue(requests.consume(GALLERY, "accountA"))
        assertFalse(requests.consume(GALLERY, "accountA"))
    }

    @Test
    fun resultFromAnotherOwnerIsRejectedAndConsumed() {
        val requests = WorkspaceMediaRequests()
        requests.restore(GALLERY.name, "accountA")
        assertFalse(requests.consume(GALLERY, "accountB"))
        assertFalse(requests.consume(GALLERY, "accountA"))
        assertTrue(requests.begin(GALLERY, "accountB"))
    }

    @Test
    fun invalidatedPermissionResultCannotBeRelabeledAsARetry() {
        val requests = WorkspaceMediaRequests()
        assertTrue(requests.begin(PERMISSION, "accountA"))
        requests.invalidate()
        assertFalse(requests.begin(PERMISSION, "accountB"))
        assertFalse(requests.consume(PERMISSION, "accountB"))
        assertTrue(requests.begin(PERMISSION, "accountB"))
        assertTrue(requests.consume(PERMISSION, "accountB"))
    }

    @Test
    fun restoredPermissionRequestCanBeRetriedAfterDenial() {
        val requests = WorkspaceMediaRequests()
        assertFalse(requests.begin(PERMISSION, null))
        requests.restore(PERMISSION.name, "accountA")
        assertTrue(requests.consume(PERMISSION, "accountA"))
        assertTrue(requests.begin(PERMISSION, "accountA"))
        assertTrue(requests.consume(PERMISSION, "accountA"))
    }
}
