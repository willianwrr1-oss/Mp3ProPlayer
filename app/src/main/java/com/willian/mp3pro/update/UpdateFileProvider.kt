package com.willian.mp3pro.update

import androidx.core.content.FileProvider

/**
 * FileProvider próprio, só para entregar o APK baixado ao instalador do Android.
 * Fica vazio de propósito: serve para ter uma authority exclusiva (applicationId + ".updates").
 */
class UpdateFileProvider : FileProvider()
