// data/network/LoggingInterceptor.kt
package  com.my.tripsenz.data.network
// data/network/LoggingInterceptor.kt
import okhttp3.Interceptor
import okhttp3.Response
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import com.my.tripsenz.data.local.ApiLogDataStore
class LoggingInterceptor(private val apiLogDataStore: ApiLogDataStore) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val apiName = request.url.encodedPath

        // Async logging
        GlobalScope.launch {
            apiLogDataStore.logApiCall(apiName)
        }

        return chain.proceed(request)
    }
}

