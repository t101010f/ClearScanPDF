package com.clearscanner.app.ui.navigation

import com.clearscanner.app.capture.CaptureSource

sealed class Destination(val route: String) {
    data object DocumentList : Destination("document_list")
    data object DocumentViewer : Destination("document_viewer/{documentId}") {
        fun createRoute(documentId: Long) = "document_viewer/$documentId"
    }
    data object Folder : Destination("folder/{folderId}") {
        fun createRoute(folderId: Long) = "folder/$folderId"
    }
    data object Capture : Destination("capture?source={source}&appendTo={appendTo}&pageId={pageId}&folderId={folderId}&insertAfter={insertAfter}") {
        fun newDocument(source: CaptureSource, folderId: Long? = null) =
            "capture?source=${source.name}" + (folderId?.let { "&folderId=$it" } ?: "")
        fun appendTo(documentId: Long, source: CaptureSource, insertAfter: Int = -1) =
            "capture?source=${source.name}&appendTo=$documentId&insertAfter=$insertAfter"
        fun editPage(pageId: Long) = "capture?source=${CaptureSource.EDIT_PAGE.name}&pageId=$pageId"
    }
    data object Signature : Destination("signature/{pageId}") {
        fun createRoute(pageId: Long) = "signature/$pageId"
    }
    data object PageOrder : Destination("reorder/{documentId}?page={page}") {
        fun createRoute(documentId: Long, page: Int) = "reorder/$documentId?page=$page"
    }
    data object Export : Destination("export/{mode}?ids={ids}") {
        fun share(ids: Collection<Long>) = "export/SHARE?ids=${ids.joinToString(",")}"
        fun save(ids: Collection<Long>) = "export/SAVE?ids=${ids.joinToString(",")}"
    }
    data object Trash : Destination("trash")
    data object Settings : Destination("settings")
    data object BackupRestore : Destination("backup_restore")
    data object Help : Destination("help")
}
