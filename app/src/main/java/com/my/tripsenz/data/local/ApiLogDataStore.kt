// data/local/ApiLogDataStore.kt
package com.my.tripsenz.data.local

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.my.tripsenz.domain.model.ApiCallEntry
import com.my.tripsenz.domain.model.ApiLog
import android.util.Log
private val Context.apiLogDataStore by preferencesDataStore(name = "api_logs")

class ApiLogDataStore(private val context: Context) {

    private val gson = Gson()
    private val DATA_KEY = stringPreferencesKey("api_logs_json")

    // Log API call
    suspend fun logApiCall(apiName: String) {
        try {
            Log.d("ApiLogDataStore", "Logging API call: $apiName")
            context.apiLogDataStore.edit { prefs ->
                val currentJson = prefs[DATA_KEY] ?: "{}"
                Log.d("ApiLogDataStore", "Current JSON: $currentJson")

                val type = object : TypeToken<MutableMap<String, ApiLog>>() {}.type
                val map: MutableMap<String, ApiLog> = gson.fromJson(currentJson, type)

                val log = map[apiName]
                val newLog = if (log == null) {
                    ApiLog(apiName, 1, listOf(ApiCallEntry(System.currentTimeMillis())))
                } else {
                    // Use emptyList() if history is null
                    val existingHistory = log.history ?: emptyList()
                    val newHistory = existingHistory + ApiCallEntry(System.currentTimeMillis())
                    log.copy(
                        callCount = log.callCount + 1,
                        history = newHistory
                    )
                }


                map[apiName] = newLog
                prefs[DATA_KEY] = gson.toJson(map)
                Log.d("ApiLogDataStore", "Updated JSON: ${prefs[DATA_KEY]}")
            }
        } catch (e: Exception) {
            Log.e("ApiLogDataStore", "Failed to log API call", e)
        }
    }

    // Observe logs
    val apiLogs: Flow<Map<String, ApiLog>> = context.apiLogDataStore.data
        .map { prefs ->
            try {
                val json = prefs[DATA_KEY] ?: "{}"
                Log.d("ApiLogDataStore", "Reading logs JSON: $json")
                val type = object : TypeToken<Map<String, ApiLog>>() {}.type
                gson.fromJson<Map<String, ApiLog>>(json, type)
            } catch (e: Exception) {
                Log.e("ApiLogDataStore", "Failed to read API logs", e)
                emptyMap()
            }
        }

}
