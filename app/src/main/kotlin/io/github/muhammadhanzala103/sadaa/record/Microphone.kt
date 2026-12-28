package io.github.muhammadhanzala103.sadaa.record

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import io.github.muhammadhanzala103.sadaa.data.MicSource
import java.io.IOException

/** Opens the microphone at 48 kHz and hands out its sound as numbers from -1 to 1. */
class Microphone(private val context: Context, source: MicSource, channels: Int, device: String) : AutoCloseable {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val record: AudioRecord
    private val shorts: ShortArray?

    /** Can be one although two were wanted: many phones have only one microphone. */
    val channels: Int

    init {
        val sources = listOf(sourceOf(source), MediaRecorder.AudioSource.MIC).distinct()
        // Best quality first; every phone can do the last one.
        val attempts = sources.flatMap { s ->
            listOf(channels, 1).distinct().flatMap { c -> listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT).map { Triple(s, c, it) } }
        }
        val (opened, attempt) = attempts.firstNotNullOfOrNull { a -> open(a.first, a.second, a.third)?.let { it to a } }
            ?: throw IOException("The microphone is not available")
        record = opened
        this.channels = attempt.second
        shorts = if (attempt.third == AudioFormat.ENCODING_PCM_16BIT) ShortArray(FRAMES * this.channels) else null
        if (device.isNotEmpty()) devices(context).firstOrNull { keyOf(it) == device }?.let(::use)
    }

    @SuppressLint("MissingPermission") // Without the permission this fails with a message to the user.
    private fun open(source: Int, channels: Int, encoding: Int): AudioRecord? {
        val mask = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minimum = AudioRecord.getMinBufferSize(RATE, mask, encoding)
        if (minimum <= 0) return null
        val bytes = RATE * channels * (if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2)
        val record = runCatching {
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(mask).setEncoding(encoding).build())
                // Two seconds of room: slow storage then costs no sound.
                .setBufferSizeInBytes(maxOf(minimum, bytes * 2))
                .build()
        }.getOrNull() ?: return null
        if (record.state == AudioRecord.STATE_INITIALIZED) return record
        record.release()
        return null
    }

    private fun sourceOf(source: MicSource): Int = when (source) {
        MicSource.Standard -> MediaRecorder.AudioSource.MIC
        MicSource.Raw ->
            if (audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") MediaRecorder.AudioSource.UNPROCESSED
            else MediaRecorder.AudioSource.VOICE_RECOGNITION
        MicSource.Voice -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
        MicSource.Camcorder -> MediaRecorder.AudioSource.CAMCORDER
    }

    private fun use(device: AudioDeviceInfo) {
        if (isBluetooth(device)) {
            if (Build.VERSION.SDK_INT >= 31) {
                audio.availableCommunicationDevices.firstOrNull { it.type == device.type }?.let { audio.setCommunicationDevice(it) }
            } else {
                @Suppress("DEPRECATION")
                audio.startBluetoothSco()
            }
            bluetooth = true
        }
        record.preferredDevice = device
    }

    private var bluetooth = false

    fun start() {
        record.startRecording()
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("Another app is using the microphone")
    }

    fun stop() {
        runCatching { record.stop() }
    }

    /** Waits for 20 ms of sound and returns the number of values, or throws when the microphone is gone. */
    fun read(out: FloatArray): Int {
        val wanted = FRAMES * channels
        val count = if (shorts == null) record.read(out, 0, wanted, AudioRecord.READ_BLOCKING) else record.read(shorts, 0, wanted, AudioRecord.READ_BLOCKING)
        if (count < 0) throw IOException("The microphone stopped ($count)")
        if (shorts != null) for (i in 0 until count) out[i] = shorts[i] / 32768f
        return count
    }

    /** Android gives silence to an app while another one, such as a call, has the microphone. */
    val silenced: Boolean
        get() = Build.VERSION.SDK_INT >= 29 && record.activeRecordingConfiguration?.isClientSilenced == true

    override fun close() {
        stop()
        record.release()
        if (bluetooth) {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            else {
                @Suppress("DEPRECATION")
                audio.stopBluetoothSco()
            }
        }
    }

    companion object {
        const val RATE = 48_000
        const val FRAMES = 960

        private fun isBluetooth(device: AudioDeviceInfo) =
            device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || (Build.VERSION.SDK_INT >= 31 && device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)

        /** Microphones that a person would choose; phones also list things like the telephone line. */
        fun devices(context: Context): List<AudioDeviceInfo> =
            context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS).filter {
                isBluetooth(it) || it.type in listOf(
                    AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
                )
            }.distinctBy(::keyOf)

        /** Stays the same when the device is plugged in again. */
        fun keyOf(device: AudioDeviceInfo): String =
            "${device.type}:${device.productName}:${if (Build.VERSION.SDK_INT >= 28) device.address else ""}"
    }
}
