package com.my.tripsenz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import com.my.tripsenz.ui.home.HomeScreen
import com.my.tripsenz.ui.theme.TripsenzTheme
import android.Manifest
import androidx.core.app.ActivityCompat
import android.util.Log

import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.my.tripsenz.data.local.ApiLogDataStore
import com.my.tripsenz.ui.components.ApiLogsViewModel
import com.my.tripsenz.ui.components.ApiLogsScreen
import com.my.tripsenz.ui.components.ApiLogsViewModelFactory
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.libraries.places.api.Places
import com.my.tripsenz.utils.logging.CrashHandler
class MainActivity : ComponentActivity() {

    private lateinit var permissionLauncher: ActivityResultLauncher<Array<String>>
    private var permissionState by mutableStateOf(false)
    private var showLogs by mutableStateOf(false)



    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Initialize Places SDK
        Places.initialize(applicationContext, getString(R.string.maps_api_key))
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(applicationContext)
        )


        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            permissionState = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
            Log.d("MainActivity", "Permission callback → permissionState=$permissionState")
        }
        val apiLogDataStore = ApiLogDataStore(this)
        setContent {
            TripsenzTheme {
                if (showLogs) {
//                    val apiLogDataStore = ApiLogDataStore(this)
//                    val viewModel = ApiLogsViewModel(apiLogDataStore)
//                    ApiLogsScreen(viewModel = viewModel,onBack = { showLogs = false } )
                    Log.d("MainActivity", "Showing ApiLogsScreen")
                    val viewModel: ApiLogsViewModel = viewModel(
                        factory = ApiLogsViewModelFactory(apiLogDataStore)
                    )
                    ApiLogsScreen(viewModel = viewModel, onBack = {
                        Log.d("MainActivity", "Back from ApiLogsScreen")
                        showLogs = false
                    })
                } else {
                    HomeScreen(
                        permissionGranted = permissionState,
                        requestPermission = { askForLocationPermissions() },


                    )
                }
            }
        }
    }

    private fun askForLocationPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }
}

