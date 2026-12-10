package app.orbit.android.link

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Opens Google's code scanner (it needs no camera permission) and hands back the text of the QR code. */
object QrScanner {
    fun scan(context: Context, onText: (String) -> Unit, onProblem: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context, options)
            .startScan()
            .addOnSuccessListener { barcode ->
                val text = barcode.rawValue
                if (text.isNullOrBlank()) onProblem("That code is empty.") else onText(text)
            }
            .addOnCanceledListener { }
            .addOnFailureListener { e ->
                onProblem("The scanner is not available (${e.message ?: e.javaClass.simpleName}). Scan with your camera app or paste the link instead.")
            }
    }
}
