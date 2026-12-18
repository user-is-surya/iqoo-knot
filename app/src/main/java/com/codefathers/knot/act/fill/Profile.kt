package com.codefathers.knot.act.fill

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * What Knot Fill may type into forms for you. Deliberately small: no passwords, OTPs, card,
 * bank, Aadhaar or PAN numbers, ever.
 */
data class Profile(
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    /** dd/MM/yyyy */
    val dob: String = "",
    val college: String = "",
    val roll: String = "",
    val address: String = "",
    val city: String = "",
    val state: String = "",
    val pincode: String = "",
) {
    val isEmpty: Boolean get() = listOf(name, email, phone, dob, college, roll, address, city, state, pincode).all { it.isBlank() }

    fun value(slot: Slot): String? = when (slot) {
        Slot.Name -> name
        Slot.FirstName -> name.trim().substringBeforeLast(' ', name.trim())
        Slot.LastName -> name.trim().let { if (' ' in it) it.substringAfterLast(' ') else "" }
        Slot.Email -> email
        Slot.Phone -> phone
        Slot.Dob -> dob
        Slot.College -> college
        Slot.Roll -> roll
        Slot.Address -> address
        Slot.City -> city
        Slot.State -> state
        Slot.Pincode -> pincode
        Slot.Blocked -> null
    }?.trim()?.takeIf { it.isNotEmpty() }

    /** Address in one line, for forms that have a single address box. */
    fun fullAddress(): String =
        listOf(address, city, listOf(state, pincode).filter { it.isNotBlank() }.joinToString(" ")).filter { it.isNotBlank() }.joinToString(", ")

    fun toJson(): String = JSONObject().apply {
        put("name", name); put("email", email); put("phone", phone); put("dob", dob); put("college", college)
        put("roll", roll); put("address", address); put("city", city); put("state", state); put("pincode", pincode)
    }.toString()

    companion object {
        fun fromJson(s: String): Profile = JSONObject(s).let { o ->
            Profile(
                o.optString("name"), o.optString("email"), o.optString("phone"), o.optString("dob"), o.optString("college"),
                o.optString("roll"), o.optString("address"), o.optString("city"), o.optString("state"), o.optString("pincode"),
            )
        }

        /** "9876543210" from "+91 98765 43210", for boxes that take 10 digits. */
        fun tenDigits(phone: String): String {
            val d = phone.filter(Char::isDigit)
            return if (d.length > 10) d.takeLast(10) else d
        }
    }
}

/** The profile, encrypted with a key that lives in the Android Keystore and never leaves it. */
object ProfileStore {
    private const val ALIAS = "knot_fill_key"
    private const val FILE = "fill_profile.bin"

    fun load(context: Context): Profile = runCatching {
        val file = File(context.noBackupFilesDir, FILE)
        if (!file.exists()) return Profile()
        val blob = Base64.decode(file.readText(), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        Profile.fromJson(String(cipher.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8))
    }.getOrDefault(Profile())

    fun save(context: Context, p: Profile) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val blob = cipher.iv + cipher.doFinal(p.toJson().toByteArray(Charsets.UTF_8))
        File(context.noBackupFilesDir, FILE).writeText(Base64.encodeToString(blob, Base64.NO_WRAP))
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }
}
