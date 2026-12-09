package app.orbit.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.orbit.android.link.BackupException
import app.orbit.android.link.BackupManager
import app.orbit.android.link.Identity
import app.orbit.android.link.LinkController
import app.orbit.android.ui.theme.OrbitColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings, Backup: one password-protected file with this phone's settings, paired PCs and identity. */
@Composable
fun BackupScreen(controller: LinkController, nav: Nav) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var restored by rememberSaveable { mutableStateOf(false) }
    var confirmSwitch by rememberSaveable { mutableStateOf(false) }
    val portable by produceState<Boolean?>(null, status) {
        value = withContext(Dispatchers.IO) { Identity.exportPortable(context) != null }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            status = try {
                withContext(Dispatchers.IO) {
                    val data = BackupManager.export(context, password)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: throw BackupException("Could not write the file.")
                }
                "Backup saved."
            } catch (e: Exception) {
                "Backup failed: ${e.message}"
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            status = try {
                val result = withContext(Dispatchers.IO) {
                    val data = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw BackupException("Could not read the file.")
                    BackupManager.restore(context, data, password)
                }
                restored = true
                "Restored ${result.settings} settings and ${result.pairedPcs} paired PC(s)." +
                    if (result.identityRestored) " Pairing is restored." else " This backup has no identity, so pair again if your PC does not connect."
            } catch (e: Exception) {
                "Restore failed: ${e.message}"
            }
        }
    }

    ScreenHeader("Backup", nav.back)
    OrbitCard {
        SectionTitle("Backup and restore")
        Muted("Save your settings and pairing in one password-protected file. After a reinstall, restore it and your PC connects without pairing again.")
        Muted("The file holds this phone's private key. Keep it somewhere safe and remember the password.")
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Backup password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = password.isNotEmpty(),
            onClick = { export.launch("orbit-phone-" + SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + ".orbitbackup") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Create backup") }
        SecondaryButton("Restore from a backup", { import.launch(arrayOf("*/*")) }, password.isNotEmpty(), Modifier.fillMaxWidth())
        status?.let { Text(it, color = OrbitColors.AccentLight) }
        if (restored) Muted("Close Orbit completely and open it again to finish. Restoring replaced this phone's settings and pairing.")
    }
    OrbitCard {
        SectionTitle("Pairing in backups")
        when (portable) {
            true -> Muted("This phone's identity is portable, so a backup restores pairing on a reinstall.")
            false -> {
                Muted("This phone's identity is locked inside Android's hardware keystore and cannot be backed up. A backup keeps your settings but a reinstall means pairing once more.")
                Muted("Switching to a portable identity fixes that for good. Your PC has to pair with this phone one more time.")
                SecondaryButton("Make pairing portable…", { confirmSwitch = true }, modifier = Modifier.fillMaxWidth())
            }
            null -> Unit
        }
    }
    if (confirmSwitch) {
        ConfirmDialog(
            title = "Make pairing portable?",
            body = "Orbit creates a new identity for this phone. After you reopen Orbit, pair with your PC once more; your PC lists the old entry, which you can forget.",
            confirmLabel = "Switch",
            onConfirm = {
                confirmSwitch = false
                scope.launch {
                    status = try {
                        withContext(Dispatchers.IO) { Identity.switchToPortable(context) }
                        restored = true
                        "Done. Close Orbit completely and open it again, then pair with your PC."
                    } catch (e: Exception) {
                        "Could not switch: ${e.message}"
                    }
                }
            },
            onDismiss = { confirmSwitch = false },
        )
    }
}
