package id.receiptly.app

internal fun matchesWorkspaceOwner(savedOwner: String?, activeOwner: String?): Boolean =
    savedOwner != null && savedOwner == activeOwner

internal enum class WorkspaceMediaAction { PERMISSION, GALLERY, CAPTURE }

internal class WorkspaceMediaRequests {
    var action: WorkspaceMediaAction? = null
        private set
    var owner: String? = null
        private set

    fun begin(request: WorkspaceMediaAction, activeOwner: String?): Boolean {
        if (action != null || activeOwner == null) return false
        action = request
        owner = activeOwner
        return true
    }

    fun consume(result: WorkspaceMediaAction, activeOwner: String?): Boolean {
        if (action != result) return false
        val matches = matchesWorkspaceOwner(owner, activeOwner)
        action = null
        owner = null
        return matches
    }

    fun invalidate() {
        // Keep the outstanding action until its callback arrives, even after logout.
        owner = null
    }

    fun restore(actionName: String?, savedOwner: String?) {
        action = WorkspaceMediaAction.entries.firstOrNull { it.name == actionName }
        owner = savedOwner.takeIf { action != null }
    }
}
