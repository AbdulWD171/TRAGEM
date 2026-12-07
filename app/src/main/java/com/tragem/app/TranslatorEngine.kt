package com.tragem.app

import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** ترجمة عربي <-> إنجليزي على الجهاز (ML Kit). تنزيل النموذج يحتاج إنترنت مرة واحدة فقط. */
object TranslatorEngine {
    private val langId = LanguageIdentification.getClient()
    private val cache = LruCache<String, String>(1000)
    private val clients = HashMap<String, Translator>()
    private val ready = HashSet<String>()
    private val lock = Mutex()

    private suspend fun translatorFor(src: String, dst: String): Translator = lock.withLock {
        val key = "$src>$dst"
        val tr = clients.getOrPut(key) {
            Translation.getClient(
                TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build()
            )
        }
        if (key !in ready) {
            tr.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            ready.add(key)
        }
        tr
    }

    /**
     * @param from "ar" أو "en" إن كانت اللغة معروفة، وإلا تُكتشف تلقائياً.
     * يرجع null إذا كان النص ليس عربياً ولا إنجليزياً أو قصيراً جداً.
     */
    suspend fun translate(raw: String, from: String? = null): String? {
        val text = raw.trim()
        if (text.length < 2) return null
        cache.get(text)?.let { return it }
        val code = from ?: langId.identifyLanguage(text).await()
        val (src, dst) = when (code) {
            "ar" -> TranslateLanguage.ARABIC to TranslateLanguage.ENGLISH
            "en" -> TranslateLanguage.ENGLISH to TranslateLanguage.ARABIC
            else -> return null
        }
        val out = translatorFor(src, dst).translate(text).await()
        cache.put(text, out)
        return out
    }
}
