package org.openprint.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.openprint.core.model.PrintHistoryEntry
import org.openprint.core.model.SavedPrinter

private val Context.openPrintDataStore: DataStore<Preferences> by preferencesDataStore(name = "openprint_store")

class PrinterRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val PRINTERS = stringPreferencesKey("saved_printers_json")
        val SELECTED_PRINTER_ID = stringPreferencesKey("selected_printer_id")
        val HISTORY = stringPreferencesKey("print_history_json")
        val LANGUAGE = stringPreferencesKey("app_language") // "ar" or "en"
    }

    val savedPrinters: Flow<List<SavedPrinter>> = context.openPrintDataStore.data.map { prefs ->
        val raw = prefs[Keys.PRINTERS] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<SavedPrinter>>(raw) }.getOrDefault(emptyList())
    }

    val selectedPrinterId: Flow<String?> = context.openPrintDataStore.data.map { prefs ->
        prefs[Keys.SELECTED_PRINTER_ID]
    }

    val printHistory: Flow<List<PrintHistoryEntry>> = context.openPrintDataStore.data.map { prefs ->
        val raw = prefs[Keys.HISTORY] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<PrintHistoryEntry>>(raw) }.getOrDefault(emptyList())
    }

    val appLanguage: Flow<String> = context.openPrintDataStore.data.map { prefs ->
        prefs[Keys.LANGUAGE] ?: "ar"
    }

    suspend fun getSavedPrintersNow(): List<SavedPrinter> = savedPrinters.first()

    suspend fun upsertPrinter(printer: SavedPrinter, selectImmediately: Boolean = true) {
        context.openPrintDataStore.edit { prefs ->
            val existing = prefs[Keys.PRINTERS]
                ?.let { runCatching { json.decodeFromString<List<SavedPrinter>>(it) }.getOrNull() }
                .orEmpty()
                .toMutableList()
            val idx = existing.indexOfFirst { it.id == printer.id || (it.host != null && it.host == printer.host && it.port == printer.port) }
            if (idx >= 0) {
                existing[idx] = printer
            } else {
                existing.add(0, printer)
            }
            prefs[Keys.PRINTERS] = json.encodeToString(existing)
            if (selectImmediately || prefs[Keys.SELECTED_PRINTER_ID].isNullOrBlank()) {
                prefs[Keys.SELECTED_PRINTER_ID] = printer.id
            }
        }
    }

    suspend fun deletePrinter(printerId: String) {
        context.openPrintDataStore.edit { prefs ->
            val existing = prefs[Keys.PRINTERS]
                ?.let { runCatching { json.decodeFromString<List<SavedPrinter>>(it) }.getOrNull() }
                .orEmpty()
                .filterNot { it.id == printerId }
            prefs[Keys.PRINTERS] = json.encodeToString(existing)
            if (prefs[Keys.SELECTED_PRINTER_ID] == printerId) {
                prefs[Keys.SELECTED_PRINTER_ID] = existing.firstOrNull()?.id ?: ""
            }
        }
    }

    suspend fun selectPrinter(printerId: String) {
        context.openPrintDataStore.edit { prefs ->
            prefs[Keys.SELECTED_PRINTER_ID] = printerId
        }
    }

    suspend fun recordHistory(entry: PrintHistoryEntry) {
        context.openPrintDataStore.edit { prefs ->
            val existing = prefs[Keys.HISTORY]
                ?.let { runCatching { json.decodeFromString<List<PrintHistoryEntry>>(it) }.getOrNull() }
                .orEmpty()
                .toMutableList()
            existing.add(0, entry)
            val trimmed = existing.take(50)
            prefs[Keys.HISTORY] = json.encodeToString(trimmed)
        }
    }

    suspend fun clearHistory() {
        context.openPrintDataStore.edit { prefs ->
            prefs[Keys.HISTORY] = "[]"
        }
    }

    suspend fun setLanguage(lang: String) {
        context.openPrintDataStore.edit { prefs ->
            prefs[Keys.LANGUAGE] = if (lang == "en") "en" else "ar"
        }
    }
}
