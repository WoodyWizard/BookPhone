package com.bookphone.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.bookphone.app.ui.home.HomeScreen
import com.bookphone.app.ui.library.AuthorDetailScreen
import com.bookphone.app.ui.library.BookDetailScreen
import com.bookphone.app.ui.library.FloatingAiTranslationMiniBar
import com.bookphone.app.ui.library.LibraryScreen
import com.bookphone.app.ui.library.LibraryTab
import com.bookphone.app.ui.library.LibraryViewModel
import com.bookphone.app.ui.library.SeriesDetailScreen
import com.bookphone.app.ui.notes.QuotesScreen
import com.bookphone.app.ui.notes.QuotesViewModel
import com.bookphone.app.ui.reader.ReaderScreen
import com.bookphone.app.ui.reader.ReaderViewModel
import com.bookphone.app.ui.settings.SettingsScreen
import com.bookphone.app.ui.vocab.FlashcardReviewScreen
import com.bookphone.app.ui.vocab.VocabScreen
import com.bookphone.app.ui.vocab.VocabViewModel

object Routes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val QUOTES = "quotes"
    const val VOCAB = "vocab"
    const val FLASHCARDS = "flashcards"
    const val SETTINGS = "settings"
    const val AUTHOR = "author/{name}"
    const val SERIES = "series/{name}"
    const val BOOK = "book/{bookId}"
    const val READER = "reader/{bookId}?ch={ch}&off={off}"

    fun author(name: String) = "author/${Uri.encode(name)}"
    fun series(name: String) = "series/${Uri.encode(name)}"
    fun book(id: Long) = "book/$id"
    fun reader(id: Long, chapter: Int = -1, charOffset: Int = -1) = "reader/$id?ch=$chapter&off=$charOffset"
}

private data class TopNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val topNavItems = listOf(
    TopNavItem(Routes.HOME, "Home", Icons.Rounded.Home),
    TopNavItem(Routes.LIBRARY, "Library", Icons.Rounded.AutoStories),
    TopNavItem(Routes.QUOTES, "Quotes", Icons.Rounded.FormatQuote),
    TopNavItem(Routes.VOCAB, "Cards", Icons.Rounded.School)
)

@Composable
fun BookPhoneAppHost(
    libraryViewModel: LibraryViewModel,
    volumePageSignal: Int,
    onPickFolder: () -> Unit,
    onReaderActiveChanged: (Boolean) -> Unit
) {
    val navController = rememberNavController()
    val vocabViewModel: VocabViewModel = viewModel()
    val quotesViewModel: QuotesViewModel = viewModel()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val dueCards by libraryViewModel.dueCardsCount.collectAsStateWithLifecycle()
    val translationJobs by libraryViewModel.translationJobs.collectAsStateWithLifecycle()
    val activeTranslationJobs = translationJobs.values.filter { it.isActive }

    val isReader = currentRoute?.startsWith("reader/") == true
    onReaderActiveChanged(isReader)

    val showBottomBar = currentRoute in setOf(Routes.HOME, Routes.LIBRARY, Routes.QUOTES, Routes.VOCAB)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                Column {
                    if (activeTranslationJobs.isNotEmpty()) {
                        FloatingAiTranslationMiniBar(
                            activeJobs = activeTranslationJobs,
                            onClick = {
                                libraryViewModel.selectTab(LibraryTab.TRANSLATED)
                                if (currentRoute != Routes.LIBRARY) {
                                    navController.navigate(Routes.LIBRARY) {
                                        popUpTo(Routes.HOME) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            }
                        )
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        topNavItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        navController.navigate(item.route) {
                                            popUpTo(Routes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    if (item.route == Routes.VOCAB && dueCards > 0) {
                                        BadgedBox(badge = { Badge { Text(dueCards.coerceAtMost(99).toString()) } }) {
                                            Icon(item.icon, contentDescription = item.label)
                                        }
                                    } else {
                                        Icon(item.icon, contentDescription = item.label)
                                    }
                                },
                                label = { Text(item.label) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = if (showBottomBar) Modifier.padding(innerPadding) else Modifier
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = libraryViewModel,
                    onOpenReader = { id -> navController.navigate(Routes.reader(id)) },
                    onOpenBookDetail = { id -> navController.navigate(Routes.book(id)) },
                    onOpenLibrary = {
                        navController.navigate(Routes.LIBRARY) {
                            popUpTo(Routes.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenTranslatedTab = {
                        libraryViewModel.selectTab(LibraryTab.TRANSLATED)
                        navController.navigate(Routes.LIBRARY) {
                            popUpTo(Routes.HOME) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenFlashcards = { navController.navigate(Routes.FLASHCARDS) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onPickFolder = onPickFolder
                )
            }

            composable(Routes.LIBRARY) {
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenAuthor = { name -> navController.navigate(Routes.author(name)) },
                    onOpenSeries = { name -> navController.navigate(Routes.series(name)) },
                    onOpenBookDetail = { id -> navController.navigate(Routes.book(id)) },
                    onOpenReader = { id -> navController.navigate(Routes.reader(id)) },
                    onOpenReaderAt = { id, ch, off -> navController.navigate(Routes.reader(id, ch, off)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onPickFolder = onPickFolder
                )
            }

            composable(Routes.QUOTES) {
                QuotesScreen(
                    viewModel = quotesViewModel,
                    onJumpToBookPosition = { bookId, ch, off ->
                        navController.navigate(Routes.reader(bookId, ch, off))
                    }
                )
            }

            composable(Routes.VOCAB) {
                VocabScreen(
                    viewModel = vocabViewModel,
                    onStartReview = { navController.navigate(Routes.FLASHCARDS) }
                )
            }

            composable(Routes.FLASHCARDS) {
                FlashcardReviewScreen(
                    viewModel = vocabViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(
                    libraryViewModel = libraryViewModel,
                    onBack = { navController.popBackStack() },
                    onPickFolder = onPickFolder
                )
            }

            composable(
                route = Routes.AUTHOR,
                arguments = listOf(navArgument("name") { type = NavType.StringType })
            ) { entry ->
                val authorName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                AuthorDetailScreen(
                    authorName = authorName,
                    viewModel = libraryViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenSeries = { s -> navController.navigate(Routes.series(s)) },
                    onOpenBookDetail = { id -> navController.navigate(Routes.book(id)) }
                )
            }

            composable(
                route = Routes.SERIES,
                arguments = listOf(navArgument("name") { type = NavType.StringType })
            ) { entry ->
                val seriesName = Uri.decode(entry.arguments?.getString("name").orEmpty())
                SeriesDetailScreen(
                    seriesName = seriesName,
                    viewModel = libraryViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenAuthor = { a -> navController.navigate(Routes.author(a)) },
                    onOpenBookDetail = { id -> navController.navigate(Routes.book(id)) },
                    onOpenReader = { id -> navController.navigate(Routes.reader(id)) }
                )
            }

            composable(
                route = Routes.BOOK,
                arguments = listOf(navArgument("bookId") { type = NavType.LongType })
            ) { entry ->
                val bookId = entry.arguments?.getLong("bookId") ?: return@composable
                BookDetailScreen(
                    bookId = bookId,
                    viewModel = libraryViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenReader = { id -> navController.navigate(Routes.reader(id)) },
                    onOpenAuthor = { a -> navController.navigate(Routes.author(a)) },
                    onOpenSeries = { s -> navController.navigate(Routes.series(s)) },
                    onOpenBookDetail = { id -> navController.navigate(Routes.book(id)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }

            composable(
                route = Routes.READER,
                arguments = listOf(
                    navArgument("bookId") { type = NavType.LongType },
                    navArgument("ch") {
                        type = NavType.IntType
                        defaultValue = -1
                    },
                    navArgument("off") {
                        type = NavType.IntType
                        defaultValue = -1
                    }
                )
            ) { entry ->
                val bookId = entry.arguments?.getLong("bookId") ?: return@composable
                val initialChapter = entry.arguments?.getInt("ch") ?: -1
                val initialCharOffset = entry.arguments?.getInt("off") ?: -1
                val readerViewModel: ReaderViewModel = viewModel()
                ReaderScreen(
                    bookId = bookId,
                    initialChapter = initialChapter,
                    initialCharOffset = initialCharOffset,
                    viewModel = readerViewModel,
                    volumePageSignal = volumePageSignal,
                    onBack = { navController.popBackStack() },
                    onOpenAnotherBook = { nextId ->
                        navController.navigate(Routes.reader(nextId)) {
                            popUpTo(Routes.READER) { inclusive = true }
                        }
                    },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                )
            }
        }
    }
}
