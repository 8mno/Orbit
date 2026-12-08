package app.orbit.android.link

import android.os.Build

/** Where received files end up, in words the user can find. */
fun receiveFolderLabel(): String =
    if (Build.VERSION.SDK_INT >= 29) "Downloads/Orbit" else "Android/data/app.orbit.android/files/Download/Orbit"
