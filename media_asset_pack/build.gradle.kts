plugins {
    id("com.android.asset-pack")
}

assetPack {
    packName = "media_asset_pack"
    dynamicDelivery {
        // On-demand: the base install stays small and this ~570 MB pack is downloaded once from
        // the Settings screen. Debug/local builds override this to install-time so a sideloaded
        // APK still contains the media (see build.gradle.kts variant handling).
        deliveryType = "on-demand"
    }
}
