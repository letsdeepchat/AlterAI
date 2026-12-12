// Voice models (Kokoro/Piper) as a Play asset pack (1.2.0: fast-follow).
//
// Play installs the lean app first, then downloads this pack straight after install, without the app asking.
// The download is done by the Play Store, so Callion still has no INTERNET permission and never runs inference
// against a server: the network is only Play's transport for the model files. Until the pack lands, calls use the
// system voice (HybridVoiceOutput falls back silently). Sideload builds bundle the models instead
// (-PbundleTtsModels=true), so this pack only matters for Play installs.
plugins { id("com.android.asset-pack") }

assetPack {
    packName.set("tts_assets")
    dynamicDelivery { deliveryType.set("fast-follow") }
}
