// reusable Loggerpackage com.my.tripsenz.utils.logging

import android.util.Log
import com.my.tripsenz.data.local.ApiLogDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

object ApiLogManager {

    private lateinit var dataStore: ApiLogDataStore

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

    fun init(dataStore: ApiLogDataStore) {
        this.dataStore = dataStore
    }

    fun log(apiName: String, method: String) {
        CoroutineScope(Dispatchers.IO).launch {
            // Log the API call and get the updated logs
            dataStore.logApiCall(apiName)

            // Optionally, get the count after logging
            val logs = dataStore.apiLogs
                .map { it[apiName]?.callCount ?: 0 }
                .first() // need kotlinx.coroutines.flow.first
            val timestamp = dateFormat.format(Date())

            Log.d(
                "ApiLogger",
                "$timestamp | METHOD=$method | API=$apiName | COUNT=$logs"
            )
        }
    }

}
