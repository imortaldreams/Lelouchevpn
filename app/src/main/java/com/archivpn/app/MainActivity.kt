package com.archivpn.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.archivpn.app.ui.AppRoot
import com.archivpn.app.ui.LelouchTheme
import com.archivpn.app.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LelouchTheme { AppRoot(vm) } }
    }
}
