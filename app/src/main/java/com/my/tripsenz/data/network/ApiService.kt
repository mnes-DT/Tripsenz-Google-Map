// data/network/ApiService.kt
package  com.my.tripsenz.data.network
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import com.my.tripsenz.data.local.ApiLogDataStore
import android.content.Context


fun provideRetrofit(context: Context): Retrofit {
    val apiLogDataStore = ApiLogDataStore(context)

    val client = OkHttpClient.Builder()
        .addInterceptor(LoggingInterceptor(apiLogDataStore))
        .build()

    return Retrofit.Builder()
        .baseUrl("https://api.example.com/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
}
