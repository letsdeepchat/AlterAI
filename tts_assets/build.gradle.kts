// Install-time asset pack: delivered with the app from Play (no runtime download by the app,
// no INTERNET permission needed), kept out of the base APK's 200 MB limit.
plugins { id("com.android.asset-pack") }

assetPack {
    packName.set("tts_assets")
    dynamicDelivery { deliveryType.set("install-time") }
}
