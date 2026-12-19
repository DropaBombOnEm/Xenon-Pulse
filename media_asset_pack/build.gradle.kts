plugins {
    id("com.android.asset-pack")
}

assetPack {
    packName = "media_asset_pack"
    dynamicDelivery {
        // install-time: this is a sideloaded app (no Play Store), so the media must ride inside the
        // APK itself. Files are merged into the APK's assets/ tree and load straight from disk.
        deliveryType = "install-time"
    }
}
