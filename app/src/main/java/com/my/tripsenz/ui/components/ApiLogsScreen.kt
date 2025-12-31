// ui/components/ApiLogsScreen.kt
package com.my.tripsenz.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.ArrowCircleLeft
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.my.tripsenz.domain.model.ApiLog
import com.my.tripsenz.domain.model.ApiCallEntry
import java.text.SimpleDateFormat
import java.util.*
import android.util.Log
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiLogsScreen(viewModel: ApiLogsViewModel, onBack: () -> Unit) {
    val logs = viewModel.apiLogs.collectAsState()
    Log.d("ApiLogsScreen", "Logs value: ${logs.value}")
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("API Logs") },
                navigationIcon = {
                    IconButton(onClick = { onBack() }) {
                        Log.d("ApiLogsScreen", "Back button clicked")
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.ArrowCircleLeft,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(8.dp)
        ) {
            items(logs.value) { log ->
                Log.d("ApiLogsScreen", "Displaying log: $log")
                ApiLogItem(log = log, dateFormat = dateFormat)
                Divider(modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}

@Composable
fun ApiLogItem(log: ApiLog, dateFormat: SimpleDateFormat) {
    Column(modifier = Modifier.fillMaxWidth()) {

        Text("API: ${log.apiName}", style = MaterialTheme.typography.bodyLarge)
        Text("Total Calls: ${log.callCount}", style = MaterialTheme.typography.bodyMedium)

        val history = log.history ?: emptyList()  // fallback if null
        history.forEachIndexed { index, entry ->
            Text(
                "Call ${index + 1}: ${dateFormat.format(Date(entry.timestamp))}",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

