package com.iannox.kibo

object KrustBridge {
    init {
        System.loadLibrary("krust")
    }

    external fun shouldReturnToMainLayout(codepoint: Int): Boolean
}