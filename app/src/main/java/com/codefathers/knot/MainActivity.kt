package com.codefathers.knot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.codefathers.knot.ui.ledger.LedgerScreen
import com.codefathers.knot.ui.theme.KnotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KnotTheme { LedgerScreen() } }
    }
}
