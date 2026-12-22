package dev.lockfeed.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.lockfeed.app.AppContainer
import dev.lockfeed.app.LockFeedApp

@Composable
fun container(): AppContainer = (LocalContext.current.applicationContext as LockFeedApp).container

@Composable
inline fun <reified VM : ViewModel> containerViewModel(crossinline create: (AppContainer) -> VM): VM {
    val c = container()
    return viewModel(factory = viewModelFactory { initializer { create(c) } })
}
