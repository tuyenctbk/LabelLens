package com.example.network

import android.util.Log
import com.example.data.ProductCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "OpenProductLookup"

data class BarcodeProductLookup(
    val barcode: String,
    val productName: String,
    val brand: String,
    val category: ProductCategory,
    val ingredientsText: String,
    val tracesText: String,
    val detectedLanguage: String,
    val sourceDatabase: String
)

class OpenProductLookupService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun lookupBarcode(barcode: String): Result<BarcodeProductLookup> = withContext(Dispatchers.IO) {
        val cleanCode = barcode.trim().filter { it.isDigit() }
        if (cleanCode.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Invalid barcode format: $barcode"))
        }

        // 1. Try Open Food Facts
        fetchFromEndpoint(
            url = "https://world.openfoodfacts.org/api/v2/product/$cleanCode.json?fields=product_name,brands,ingredients_text,ingredients_text_en,ingredients_text_fr,ingredients_text_ja,traces,allergens,lang,categories_tags",
            barcode = cleanCode,
            defaultCategory = ProductCategory.FOOD,
            sourceDatabase = "Open Food Facts"
        )?.let { return@withContext Result.success(it) }

        // 2. Fallback to Open Beauty Facts (for cosmetics & skincare)
        fetchFromEndpoint(
            url = "https://world.openbeautyfacts.org/api/v2/product/$cleanCode.json?fields=product_name,brands,ingredients_text,ingredients_text_en,ingredients_text_fr,ingredients_text_ja,traces,allergens,lang,categories_tags",
            barcode = cleanCode,
            defaultCategory = ProductCategory.SKINCARE,
            sourceDatabase = "Open Beauty Facts"
        )?.let { return@withContext Result.success(it) }

        Result.failure(
            NoSuchElementException(
                "Barcode $cleanCode wasn't found in open product databases. Point the camera at the printed ingredient list to decode directly!"
            )
        )
    }

    private fun fetchFromEndpoint(
        url: String,
        barcode: String,
        defaultCategory: ProductCategory,
        sourceDatabase: String
    ): BarcodeProductLookup? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "LabelLensAndroid/1.0 (https://labellens.app)")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                parseOpenProductJson(barcode, body, defaultCategory, sourceDatabase)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Lookup failed on $sourceDatabase for $barcode: ${e.message}")
            null
        }
    }

    companion object {
        fun parseOpenProductJson(
            barcode: String,
            jsonBody: String,
            defaultCategory: ProductCategory,
            sourceDatabase: String
        ): BarcodeProductLookup? {
            if (jsonBody.isBlank()) return null
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
            if (root.optInt("status", 0) != 1) return null
            val product = root.optJSONObject("product") ?: return null

            val rawName = product.optString("product_name", "").trim()
            val brand = product.optString("brands", "").trim()
            val displayName = when {
                rawName.isNotBlank() && brand.isNotBlank() && !rawName.contains(brand, ignoreCase = true) ->
                    "$brand — $rawName"
                rawName.isNotBlank() -> rawName
                brand.isNotBlank() -> "$brand ($barcode)"
                else -> "Barcode $barcode"
            }.take(120)

            val ingredientsText = listOf(
                product.optString("ingredients_text", ""),
                product.optString("ingredients_text_en", ""),
                product.optString("ingredients_text_fr", ""),
                product.optString("ingredients_text_ja", "")
            ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

            if (ingredientsText.isBlank()) return null

            val tracesRaw = product.optString("traces", "").trim()
            val cleanedTraces = tracesRaw
                .split(',')
                .map { it.substringAfter(':').replace('-', ' ').trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
            val tracesLine = if (cleanedTraces.isNotBlank()) "May contain traces of: $cleanedTraces" else ""

            val langCode = product.optString("lang", "en").trim().lowercase()
            val detectedLang = when (langCode) {
                "ja" -> "Japanese"
                "ko" -> "Korean"
                "zh" -> "Chinese"
                "fr" -> "French"
                "de" -> "German"
                "es" -> "Spanish"
                else -> "English"
            }

            val categoriesArr = product.optJSONArray("categories_tags")
            val categoryTags = buildList {
                if (categoriesArr != null) {
                    for (i in 0 until categoriesArr.length()) {
                        add(categoriesArr.optString(i, "").lowercase())
                    }
                }
            }
            val category = when {
                defaultCategory == ProductCategory.SKINCARE -> ProductCategory.SKINCARE
                categoryTags.any { it.contains("cosmetic") || it.contains("makeup") } -> ProductCategory.COSMETIC
                categoryTags.any { it.contains("skin") || it.contains("shampoo") || it.contains("lotion") } -> ProductCategory.SKINCARE
                categoryTags.any { it.contains("supplement") || it.contains("vitamin") } -> ProductCategory.SUPPLEMENT
                else -> defaultCategory
            }

            return BarcodeProductLookup(
                barcode = barcode,
                productName = displayName,
                brand = brand,
                category = category,
                ingredientsText = ingredientsText,
                tracesText = tracesLine,
                detectedLanguage = "$detectedLang ($sourceDatabase)",
                sourceDatabase = sourceDatabase
            )
        }
    }
}
