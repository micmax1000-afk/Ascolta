package com.micmax.ascolta

import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// ======================= Aggiornamenti dall'app (GitHub Releases) =======================

fun MainActivity.checkForUpdate(manual: Boolean) {
    if (manual) toast("Controllo aggiornamenti…")
    Thread {
        val res = runCatching { Updater.fetchLatest(this) }
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            val r = res.getOrNull()
            when {
                res.isFailure -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Aggiornamenti")
                    .setMessage("Controllo non riuscito: verifica la connessione e riprova.")
                    .setPositiveButton("OK", null).show()
                r == null -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Aggiornamenti")
                    .setMessage("Non ci sono ancora versioni pubblicate.").setPositiveButton("OK", null).show()
                !UpdateLogic.isNewer(r, Updater.installedCode(this)) -> if (manual) MaterialAlertDialogBuilder(this).setTitle("Sei aggiornato")
                    .setMessage("Hai già l'ultima versione (${Updater.installedName(this)}, build ${Updater.installedCode(this)}).")
                    .setPositiveButton("OK", null).show()
                else -> MaterialAlertDialogBuilder(this).setTitle("Nuova versione: ${r.name}")
                    .setMessage((r.notes.take(1200).ifBlank { "Miglioramenti e correzioni." }) +
                        (if (r.size > 0) "\n\nDimensione: %.1f MB".format(r.size / 1048576.0) else ""))
                    .setPositiveButton("Aggiorna") { _, _ -> downloadUpdate(r) }
                    .setNegativeButton("Più tardi", null).show()
            }
        }
    }.start()
}

fun MainActivity.downloadUpdate(r: UpdateLogic.Release) {
    if (!Updater.canInstall(this)) {
        MaterialAlertDialogBuilder(this).setTitle("Permesso necessario")
            .setMessage("Per installare l'aggiornamento Android chiede di consentire ad Ascolta di installare app sconosciute. Attivalo nella pagina che si apre, poi torna qui e tocca di nuovo «Aggiorna».")
            .setPositiveButton("Apri impostazioni") { _, _ -> runCatching { startActivity(Updater.installPermissionIntent(this)) } }
            .setNegativeButton("Annulla", null).show()
        return
    }
    val bar = com.google.android.material.progressindicator.LinearProgressIndicator(this).apply { isIndeterminate = true; max = 100 }
    val label = TextView(this).apply { text = "Download in corso…"; setPadding(0, 0, 0, dp(8)) }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(16), dp(24), 0)
        addView(label); addView(bar)
    }
    val dlg = MaterialAlertDialogBuilder(this).setTitle("Aggiornamento ${r.name}").setView(box).setCancelable(false).show()
    Thread {
        val res = runCatching {
            Updater.download(this, r) { p -> runOnUiThread { if (p >= 0) { bar.isIndeterminate = false; bar.setProgressCompat(p, true); label.text = "Download $p%" } } }
        }
        runOnUiThread {
            runCatching { dlg.dismiss() }
            val apk = res.getOrNull()
            if (apk == null) {
                MaterialAlertDialogBuilder(this).setTitle("Download non riuscito")
                    .setMessage("Verifica la connessione e riprova. (${res.exceptionOrNull()?.message ?: "errore sconosciuto"})")
                    .setPositiveButton("OK", null).show()
                return@runOnUiThread
            }
            when (Updater.sameSignature(this, apk)) {
                true -> {
                    Updater.rememberNotes(this, r)
                    runCatching { Updater.install(this, apk) }.onFailure { toast("Impossibile avviare l'installazione") }
                }
                false -> MaterialAlertDialogBuilder(this).setTitle("Firma diversa")
                    .setMessage("Questa versione è firmata con una chiave diversa da quella installata: Android chiederà di disinstallare l'app, e i dati andrebbero persi.\\n\\nPrima esporta i tuoi dati (Impostazioni → «Esporta i miei dati»), poi disinstalla Ascolta e installa la nuova versione.")
                    .setPositiveButton("Esporta i miei dati") { _, _ -> shareFile("ascolta.json", "application/json", Backup.export(this)) }
                    .setNegativeButton("Annulla", null).show()
                null -> MaterialAlertDialogBuilder(this).setTitle("Firma non verificabile")
                    .setMessage("Non riesco a verificare la firma dell'APK. Per proteggere l'app e i tuoi dati, l'installazione è stata bloccata. Riprova a scaricare l'aggiornamento.")
                    .setPositiveButton("OK", null).show()
            }
        }
    }.start()
}

/** «Novità» una volta sola dopo un aggiornamento. */
fun MainActivity.showNewsAfterUpdate() {
    val (name, notes) = Updater.pendingNews(this) ?: return
    MaterialAlertDialogBuilder(this).setTitle("🎉 Novità di $name")
        .setMessage(notes.take(2500)).setPositiveButton("OK", null).show()
}
