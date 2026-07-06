package com.syncstream.app

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** iOS giriş noktası — SwiftUI tarafı bu controller'ı sarmalayarak gösterir. */
fun MainViewController(): UIViewController = ComposeUIViewController { App() }
