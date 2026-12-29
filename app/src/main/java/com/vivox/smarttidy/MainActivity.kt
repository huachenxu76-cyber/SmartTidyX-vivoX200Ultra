package com.vivox.smarttidy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vivox.smarttidy.ui.DesktopEdgeDockController
import com.vivox.smarttidy.ui.MainScreen
import com.vivox.smarttidy.ui.MainViewModel
import com.vivox.smarttidy.ui.theme.SmartTidyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Ensure legacy v2.x floating right-edge box is turned off so desktop stays 100% pure OriginOS
        DesktopEdgeDockController.setEnabled(this, false)
        setContent {
            SmartTidyTheme {
                val vm: MainViewModel = viewModel()
                MainScreen(viewModel = vm)
            }
        }
    }
}
