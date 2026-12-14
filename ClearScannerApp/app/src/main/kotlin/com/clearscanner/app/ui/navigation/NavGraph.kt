package com.clearscanner.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.clearscanner.app.capture.CaptureHostScreen
import com.clearscanner.app.capture.CaptureSource
import com.clearscanner.app.signature.AnnotationScreen
import com.clearscanner.app.ui.backup.BackupRestoreScreen
import com.clearscanner.app.ui.export.ExportScreen
import com.clearscanner.app.ui.help.HelpScreen
import com.clearscanner.app.ui.reorder.PageOrderScreen
import com.clearscanner.app.ui.list.DocumentListScreen
import com.clearscanner.app.ui.settings.SettingsScreen
import com.clearscanner.app.ui.trash.TrashScreen
import com.clearscanner.app.ui.viewer.DocumentViewerScreen

@Composable
fun ClearScannerNavHost(navController: NavHostController) {
    NavHost(navController = navController, startDestination = Destination.DocumentList.route) {
        composable(Destination.DocumentList.route) {
            DocumentListScreen(
                onOpenDocument = { documentId ->
                    navController.navigate(Destination.DocumentViewer.createRoute(documentId))
                },
                onOpenCapture = { source, folderId -> navController.navigate(Destination.Capture.newDocument(source, folderId)) },
                onOpenFolder = { navController.navigate(Destination.Folder.createRoute(it)) },
                onOpenTrash = { navController.navigate(Destination.Trash.route) },
                onOpenSettings = { navController.navigate(Destination.Settings.route) },
                onOpenBackupRestore = { navController.navigate(Destination.BackupRestore.route) },
                onOpenHelp = { navController.navigate(Destination.Help.route) },
                onShareDocuments = { navController.navigate(Destination.Export.share(it)) },
                onSaveDocuments = { navController.navigate(Destination.Export.save(it)) }
            )
        }
        composable(
            route = Destination.Folder.route,
            arguments = listOf(navArgument("folderId") { type = NavType.LongType })
        ) {
            DocumentListScreen(
                onOpenDocument = { navController.navigate(Destination.DocumentViewer.createRoute(it)) },
                onOpenCapture = { source, folderId -> navController.navigate(Destination.Capture.newDocument(source, folderId)) },
                onOpenFolder = { navController.navigate(Destination.Folder.createRoute(it)) },
                onOpenTrash = { navController.navigate(Destination.Trash.route) },
                onOpenSettings = { navController.navigate(Destination.Settings.route) },
                onOpenBackupRestore = { navController.navigate(Destination.BackupRestore.route) },
                onOpenHelp = { navController.navigate(Destination.Help.route) },
                onShareDocuments = { navController.navigate(Destination.Export.share(it)) },
                onSaveDocuments = { navController.navigate(Destination.Export.save(it)) },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Destination.DocumentViewer.route,
            arguments = listOf(navArgument("documentId") { type = NavType.LongType })
        ) {
            DocumentViewerScreen(
                onBack = { navController.popBackStack() },
                onAddPages = { documentId, source, afterIndex ->
                    navController.navigate(Destination.Capture.appendTo(documentId, source, afterIndex))
                },
                onEditPage = { pageId -> navController.navigate(Destination.Capture.editPage(pageId)) },
                onAddSignature = { pageId -> navController.navigate(Destination.Signature.createRoute(pageId)) },
                onReorderPages = { documentId, page -> navController.navigate(Destination.PageOrder.createRoute(documentId, page)) },
                onShare = { navController.navigate(Destination.Export.share(listOf(it))) },
                onSaveToStorage = { navController.navigate(Destination.Export.save(listOf(it))) },
                onOpenDocument = { id ->
                    navController.navigate(Destination.DocumentViewer.createRoute(id)) {
                        popUpTo(Destination.DocumentViewer.route) { inclusive = true }
                    }
                }
            )
        }
        composable(
            route = Destination.Capture.route,
            arguments = listOf(
                navArgument("source") { type = NavType.StringType; defaultValue = CaptureSource.CAMERA.name },
                navArgument("appendTo") { type = NavType.LongType; defaultValue = -1L },
                navArgument("pageId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("folderId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("insertAfter") { type = NavType.IntType; defaultValue = -1 }
            )
        ) { entry ->
            val isNewDocument = (entry.arguments?.getLong("appendTo") ?: -1L) < 0 &&
                (entry.arguments?.getLong("pageId") ?: -1L) < 0
            CaptureHostScreen(
                onFinished = { documentId ->
                    if (isNewDocument) {
                        navController.navigate(Destination.DocumentViewer.createRoute(documentId)) {
                            popUpTo(entry.destination.id) { inclusive = true }
                        }
                    } else {
                        val afterIndex = entry.arguments?.getInt("insertAfter") ?: -1
                        if (afterIndex >= 0) {
                            // The viewer scrolls to the first inserted page.
                            navController.previousBackStackEntry?.savedStateHandle?.set("scrollToPage", afterIndex + 1)
                        }
                        navController.popBackStack()
                    }
                },
                onCancel = { navController.popBackStack() }
            )
        }
        composable(
            route = Destination.Signature.route,
            arguments = listOf(navArgument("pageId") { type = NavType.LongType })
        ) {
            AnnotationScreen(onDone = { navController.popBackStack() })
        }
        composable(
            route = Destination.PageOrder.route,
            arguments = listOf(
                navArgument("documentId") { type = NavType.LongType },
                navArgument("page") { type = NavType.IntType; defaultValue = 0 }
            )
        ) { entry ->
            val page = entry.arguments?.getInt("page") ?: 0
            PageOrderScreen(
                onBack = { navController.popBackStack() },
                onSaved = { remaining ->
                    if (remaining > 0) {
                        navController.previousBackStackEntry?.savedStateHandle?.set("scrollToPage", page.coerceAtMost(remaining - 1))
                    }
                    navController.popBackStack()
                }
            )
        }
        composable(
            route = Destination.Export.route,
            arguments = listOf(
                navArgument("mode") { type = NavType.StringType },
                navArgument("ids") { type = NavType.StringType; defaultValue = "" }
            )
        ) {
            ExportScreen(onBack = { navController.popBackStack() })
        }
        composable(Destination.Trash.route) {
            TrashScreen(onBack = { navController.popBackStack() })
        }
        composable(Destination.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(Destination.BackupRestore.route) {
            BackupRestoreScreen(onBack = { navController.popBackStack() })
        }
        composable(Destination.Help.route) {
            HelpScreen(onBack = { navController.popBackStack() })
        }
    }
}
