package io.github.nanamochi.gsdem.export

import io.github.nanamochi.gsdem.export.cpu.CpuBackend
import io.github.nanamochi.gsdem.export.ffmpeg.FfmpegVideoEncoder
import io.github.nanamochi.gsdem.export.linux.vaapi.VaapiBackend
import io.github.nanamochi.gsdem.export.macos.videotoolbox.VideoToolboxBackend
import io.github.nanamochi.gsdem.export.windows.amf.AmfBackend

enum class ExportBackend(val labelKey: String) {
    VAAPI("export.encoder.vaapi"),
    AMF("export.encoder.amf"),
    VIDEOTOOLBOX("export.encoder.videotoolbox"),
    CPU("export.encoder.cpu");

    fun isAvailable(): Boolean =
        when (this) {
            VAAPI -> VaapiBackend.isAvailable()
            AMF -> AmfBackend.isAvailable()
            VIDEOTOOLBOX -> VideoToolboxBackend.isAvailable()
            CPU -> CpuBackend.isAvailable()
        }

    internal fun videoEncoder(): FfmpegVideoEncoder? =
        when (this) {
            AMF -> AmfBackend.videoEncoder
            VIDEOTOOLBOX -> VideoToolboxBackend.videoEncoder
            CPU -> CpuBackend.videoEncoder
            VAAPI -> null
        }
}
