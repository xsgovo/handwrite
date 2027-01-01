package com.xsgovo.handwrite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.xsgovo.handwrite.core.designsystem.HandwriteTheme
import com.xsgovo.handwrite.core.designsystem.HandwriteThemeMode
import com.xsgovo.handwrite.core.model.StartupTarget
import com.xsgovo.handwrite.core.model.ThemeMode
import com.xsgovo.handwrite.feature.editor.EditorRoute
import com.xsgovo.handwrite.feature.export.ExportRoute
import com.xsgovo.handwrite.feature.library.LibraryRoute
import com.xsgovo.handwrite.feature.settings.SettingsRoute
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.Serializable

private sealed interface StartDestination : java.io.Serializable

@Serializable
private data class EditorDestination(
    val sessionId: String,
    val documentId: Long? = null,
    val folderId: Long? = null,
) : StartDestination

private fun editorSession(documentId: Long? = null, folderId: Long? = null) =
    EditorDestination(UUID.randomUUID().toString(), documentId, folderId)

@Serializable
private data object LibraryDestination : StartDestination

@Serializable
private data object SettingsDestination

@Serializable
private data class ExportDestination(val documentId: Long)

// 领域主题枚举到设计系统枚举的映射收口在 :app：designsystem 不依赖 document。
private fun ThemeMode.toHandwriteThemeMode(): HandwriteThemeMode = when (this) {
    ThemeMode.SYSTEM -> HandwriteThemeMode.SYSTEM
    ThemeMode.LIGHT -> HandwriteThemeMode.LIGHT
    ThemeMode.DARK -> HandwriteThemeMode.DARK
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var pageImageSharer: PageImageSharer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appViewModel: HandwriteAppViewModel = hiltViewModel()
            val settingsState = appViewModel.settings.collectAsState()
            val settings = settingsState.value ?: return@setContent
            var initial by rememberSaveable { mutableStateOf<StartDestination?>(null) }
            var welcome by rememberSaveable { mutableStateOf(!settings.hasCompletedOnboarding) }
            val start = initial
            if (start == null) {
                // 启动选择只执行一次。先确定目的地，避免文档库参与恢复笔记的首帧和转场。
                LaunchedEffect(Unit) {
                    initial = when {
                        welcome -> {
                            appViewModel.completeOnboarding()
                            LibraryDestination
                        }
                        settings.startupTarget == StartupTarget.BLANK_CANVAS -> editorSession()
                        settings.startupTarget == StartupTarget.LAST_DOCUMENT ->
                            appViewModel.lastDocument(settings)?.let { editorSession(it) }
                                ?: LibraryDestination
                        else -> LibraryDestination
                    }
                }
                return@setContent
            }
            val navController = rememberNavController()

            fun openEditor(id: Long?, folderId: Long? = null) {
                welcome = false
                navController.navigate(editorSession(id, folderId))
            }

            HandwriteTheme(themeMode = settings.themeMode.toHandwriteThemeMode(), dynamicColor = settings.dynamicColor) {
                NavHost(
                    navController = navController,
                    startDestination = start,
                ) {
                    composable<EditorDestination> { backStackEntry ->
                        val destination = backStackEntry.toRoute<EditorDestination>()
                        EditorRoute(
                            documentId = destination.documentId,
                            folderId = destination.folderId,
                            onLibrary = {
                                if (navController.previousBackStackEntry != null) {
                                    navController.popBackStack()
                                } else {
                                    navController.navigate(LibraryDestination) {
                                        popUpTo<EditorDestination> { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onSettings = { navController.navigate(SettingsDestination) { launchSingleTop = true } },
                            onExport = { documentId ->
                                navController.navigate(ExportDestination(documentId)) { launchSingleTop = true }
                            },
                            onShare = { request -> pageImageSharer.share(request, settingsState.value ?: settings) },
                            onExitApplication = ::finishAndRemoveTask,
                        )
                    }
                    composable<LibraryDestination> {
                        LibraryRoute(
                            welcome = welcome,
                            onNewDocument = { folderId -> openEditor(null, folderId) },
                            onOpenDocument = { openEditor(it) },
                            onExport = { documentId ->
                                navController.navigate(ExportDestination(documentId)) { launchSingleTop = true }
                            },
                            onSettings = { navController.navigate(SettingsDestination) { launchSingleTop = true } },
                        )
                    }
                    composable<SettingsDestination> {
                        SettingsRoute(onBack = { navController.popBackStack() })
                    }
                    composable<ExportDestination> { backStackEntry ->
                        val destination = backStackEntry.toRoute<ExportDestination>()
                        ExportRoute(
                            documentId = destination.documentId,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }
}
