package com.my.tripsenz.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.tripsenz.data.local.ApiLogDataStore
import com.my.tripsenz.domain.model.ApiLog
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

//class ApiLogsViewModel(private val dataStore: ApiLogDataStore) : ViewModel() {
//
//    // StateFlow for Compose to observe
//    val apiLogs: StateFlow<List<ApiLog>> = dataStore.apiLogs
//        .map { logsMap ->
//            logsMap.values.sortedByDescending { log ->
//                log.history.maxOfOrNull { it.timestamp } ?: 0L
//            }
//        }
//        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
//
//}


import androidx.lifecycle.ViewModelProvider
import  android.util.Log

class ApiLogsViewModel(private val dataStore: ApiLogDataStore) : ViewModel() {

    val apiLogs: StateFlow<List<ApiLog>> = dataStore.apiLogs
        .map { logsMap ->
            Log.d("ApiLogsViewModel", "Received logs map: $logsMap")
            logsMap.values.sortedByDescending { log ->
                log.history.maxOfOrNull { it.timestamp } ?: 0L
            }
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
}

// Factory for lifecycle-aware ViewModel
class ApiLogsViewModelFactory(private val dataStore: ApiLogDataStore) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ApiLogsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ApiLogsViewModel(dataStore) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

