package org.mewx.wenku8.data.update

import androidx.core.content.FileProvider

/**
 * Flavor-isolated [FileProvider] exposing verified downloaded update APKs in `cacheDir/updates/`.
 * Strictly compiled into the `default` flavor so `playstore` builds carry zero self-update entries.
 */
class UpdateApkFileProvider : FileProvider()
