package com.example.cbtstudy

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.android.volley.Request
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import org.json.JSONObject

private const val TAG = "CBT_Api"

object ApiService {

    fun getDeviceId(context: Context): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"

    fun verifyPin(
        context: Context,
        pin: String,
        onResult: (success: Boolean, urlOrError: String?, sesiId: Int, token: String,
                   exitPinHash: String, info: SesiInfo?) -> Unit
    ) {
        val queue    = Volley.newRequestQueue(context)
        val deviceId = getDeviceId(context)

        val req = object : StringRequest(
            Method.POST, AppConfig.API_VERIFY,
            { response ->
                Log.d(TAG, "verifyPin: $response")
                try {
                    val json = JSONObject(response)
                    if (json.getString("status") == "success") {
                        val d = json.getJSONObject("data")
                        onResult(
                            true,
                            d.getString("url"),
                            d.optInt("sesi_id", 0),
                            d.optString("token", ""),
                            d.optString("exit_pin_hash", ""),
                            SesiInfo(
                                peserta     = d.optString("peserta"),
                                nis         = d.optString("nis"),
                                kelas       = d.optString("kelas"),
                                namaUjian   = d.optString("nama_ujian"),
                                durasiMenit = d.optInt("durasi_menit", 90),
                                mulaiAt     = d.optString("mulai_at"),
                                selesaiAt   = d.optString("selesai_at")
                            )
                        )
                    } else {
                        onResult(false, json.optString("message","Gagal"), 0,"","",null)
                    }
                } catch (e: Exception) {
                    onResult(false, "Parse error: ${e.message}", 0,"","",null)
                }
            },
            { error ->
                val msg = if (error.networkResponse != null)
                    "Server error (${error.networkResponse.statusCode})"
                else "Tidak bisa konek server. Cek WiFi."
                onResult(false, msg, 0,"","",null)
            }
        ) {
            override fun getParams() = mapOf("pin" to pin, "device_id" to deviceId)
        }
        queue.add(req)
    }

    fun logAktivitas(context: Context, sesiId: Int, token: String,
                     jenis: String, keterangan: String = "", skor: Float = 0f) {
        if (sesiId <= 0 || token.isEmpty()) return
        val queue = Volley.newRequestQueue(context)
        val req = object : StringRequest(
            Method.POST, AppConfig.API_LOG,
            { Log.d(TAG, "log[$jenis] ok") },
            { Log.w(TAG, "log[$jenis] fail") }
        ) {
            override fun getParams() = mapOf(
                "sesi_id"    to sesiId.toString(),
                "token"      to token,
                "jenis"      to jenis,
                "keterangan" to keterangan,
                "skor"       to skor.toString()
            )
        }
        queue.add(req)
    }

    fun diskualifikasiSesi(context: Context, sesiId: Int, token: String, onResult: (Boolean) -> Unit) {
        if (sesiId <= 0 || token.isEmpty()) {
            onResult(false)
            return
        }
        val queue = Volley.newRequestQueue(context)
        val req = object : StringRequest(
            Method.POST, AppConfig.API_DISKUALIFIKASI,
            { response ->
                try {
                    val json = JSONObject(response)
                    val ok = json.getString("status") == "success"
                    onResult(ok)
                } catch (e: Exception) {
                    onResult(false)
                }
            },
            { onResult(false) }
        ) {
            override fun getParams() = mapOf(
                "sesi_id" to sesiId.toString(),
                "token"    to token
            )
        }
        queue.add(req)
    }

    /**
     * Verifikasi PIN keluar ke server.
     * Server hanya membutuhkan sesi_id dan pin_keluar (tanpa token).
     */
    fun verifyExitPin(
        context: Context,
        sesiId: Int,
        pinKeluar: String,
        onResult: (success: Boolean, message: String) -> Unit
    ) {
        val queue = Volley.newRequestQueue(context)
        val req = object : StringRequest(
            Method.POST, AppConfig.API_VERIFY_EXIT,
            { response ->
                Log.d(TAG, "verifyExit: $response")
                try {
                    val json = JSONObject(response)
                    val ok = json.getString("status") == "success"
                    onResult(ok, json.optString("message", ""))
                } catch (e: Exception) {
                    onResult(false, "Parse error: ${e.message}")
                }
            },
            { error ->
                Log.e(TAG, "verifyExit error", error)
                onResult(false, "Tidak bisa konek server.")
            }
        ) {
            override fun getParams() = mapOf(
                "sesi_id"    to sesiId.toString(),
                "pin_keluar" to pinKeluar
            )
        }
        queue.add(req)
    }
}

data class SesiInfo(
    val peserta: String, val nis: String, val kelas: String,
    val namaUjian: String, val durasiMenit: Int,
    val mulaiAt: String, val selesaiAt: String
)