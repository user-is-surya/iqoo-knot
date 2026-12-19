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
    /** Which persona this is: Personal, Work, College, Parent, or your own name for it. */
    val label: String = "Personal",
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
    val company: String = "",
    val jobTitle: String = "",
    /** Apps (package names) and websites (domains) where this persona is used first. */
    val apps: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = listOf(name, email, phone, dob, college, roll, address, city, state, pincode, company, jobTitle).all { it.isBlank() }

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
        Slot.Company -> company
        Slot.JobTitle -> jobTitle
        Slot.Blocked -> null
    }?.trim()?.takeIf { it.isNotEmpty() }

    /** Address in one line, for forms that have a single address box. */
    fun fullAddress(): String =
        listOf(address, city, listOf(state, pincode).filter { it.isNotBlank() }.joinToString(" ")).filter { it.isNotBlank() }.joinToString(", ")

    fun toJson(): String = toJsonObject().toString()

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("label", label); put("company", company); put("jobTitle", jobTitle); put("apps", org.json.JSONArray(apps))
        put("name", name); put("email", email); put("phone", phone); put("dob", dob); put("college", college)
        put("roll", roll); put("address", address); put("city", city); put("state", state); put("pincode", pincode)
    }

    companion object {
        fun fromJson(s: String): Profile = fromJsonObject(JSONObject(s))

        fun fromJsonObject(o: JSONObject): Profile = o.let { o ->
            Profile(
                o.optString("label").ifBlank { "Personal" },
                o.optString("name"), o.optString("email"), o.optString("phone"), o.optString("dob"), o.optString("college"),
                o.optString("roll"), o.optString("address"), o.optString("city"), o.optString("state"), o.optString("pincode"),
                o.optString("company"), o.optString("jobTitle"),
                o.optJSONArray("apps")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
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

    /** The first persona (your main one). */
    fun load(context: Context): Profile = loadAll(context).first()

    /** Every persona, never empty. A profile saved before personas existed comes back as "Personal". */
    fun loadAll(context: Context): List<Profile> = runCatching {
        val file = File(context.noBackupFilesDir, FILE)
        if (!file.exists()) return listOf(Profile())
        val blob = Base64.decode(file.readText(), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        Personas.decode(String(cipher.doFinal(blob, 12, blob.size - 12), Charsets.UTF_8))
    }.getOrDefault(listOf(Profile()))

    /** The persona to use in this app or site: see [Personas.pick]. */
    fun forApp(context: Context, pkg: String?, domain: String?): Profile = Personas.pick(loadAll(context), pkg, domain)

    fun save(context: Context, p: Profile) {
        val all = loadAll(context).toMutableList()
        val i = all.indexOfFirst { it.label.equals(p.label, true) }
        if (i >= 0) all[i] = p else all += p
        saveAll(context, all)
    }

    fun saveAll(context: Context, list: List<Profile>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val blob = cipher.iv + cipher.doFinal(Personas.encode(list.ifEmpty { listOf(Profile()) }).toByteArray(Charsets.UTF_8))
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
