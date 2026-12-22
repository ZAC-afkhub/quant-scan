package com.quantscan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quantscan.ui.MainViewModel
import com.quantscan.ui.MainViewModelFactory
import com.quantscan.ui.QuantScanApp
import com.quantscan.ui.QuantScanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as QuantScanApplication).container

        setContent {
            QuantScanTheme {
                val vm: MainViewModel = viewModel(factory = MainViewModelFactory(container))
                QuantScanApp(viewModel = vm)
            }
        }
    }
}
