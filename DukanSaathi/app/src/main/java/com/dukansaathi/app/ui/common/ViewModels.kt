package com.dukansaathi.app.ui.common

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.di.AppContainer

/** Builds ViewModels with the app container and navigation arguments (SavedStateHandle). */
inline fun <reified VM : ViewModel> appFactory(crossinline create: (DukanSaathiApp, AppContainer, SavedStateHandle) -> VM): ViewModelProvider.Factory =
    viewModelFactory {
        initializer {
            val app = this[APPLICATION_KEY] as DukanSaathiApp
            create(app, app.container, createSavedStateHandle())
        }
    }
