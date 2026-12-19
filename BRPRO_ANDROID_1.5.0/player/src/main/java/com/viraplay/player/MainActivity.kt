package com.viraplay.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Estado do picture-in-picture, isolado do player aprovado.
 * So o PlayerScreen em tela cheia (celular/tablet, tocando) marca
 * [eligible]; a home/previa e a TV nunca marcam. [inPictureInPicture]
 * serve para o player esconder controles e sobreposicoes em PiP.
 */
object BrProPictureInPicture {
    var eligible by mutableStateOf(false)
    var inPictureInPicture by mutableStateOf(false)
}

class MainActivity : ComponentActivity() {
    private var orientationBeforePip: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Fundo escuro desde o primeiro frame para evitar o clarão/cinza em algumas Android TV.
        window.setBackgroundDrawable(ColorDrawable(Color.rgb(2, 7, 17)))

        // Usa apenas o splash nativo. Na Android TV não seguramos uma tela vazia artificialmente.
        installSplashScreen()

        super.onCreate(savedInstanceState)

        setContent { StartupGate { BrProApp() } }
    }

    /** Chamado pelo PlayerScreen quando a reproducao entra/sai do estado elegivel. */
    fun updatePictureInPictureEligibility(eligible: Boolean) {
        BrProPictureInPicture.eligible = eligible
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // API 31+: o sistema entra em PiP sozinho ao sair do app,
            // somente enquanto elegivel (tela cheia tocando, sem TV).
            runCatching { setPictureInPictureParams(pictureInPictureParams(eligible)) }
        }
    }

    private fun pictureInPictureParams(autoEnter: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // API 26-30 nao tem auto-enter: entra manualmente, e so se o
        // player de tela cheia estiver tocando (nunca home/previa/TV).
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S &&
            BrProPictureInPicture.eligible &&
            !isInPictureInPictureMode
        ) {
            runCatching { enterPictureInPictureMode(pictureInPictureParams(false)) }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        BrProPictureInPicture.inPictureInPicture = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            // Em PiP nao forca orientacao; guarda a anterior para voltar
            // exatamente como estava ao expandir de novo.
            if (orientationBeforePip == null) orientationBeforePip = requestedOrientation
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            orientationBeforePip?.let { requestedOrientation = it }
            orientationBeforePip = null
        }
    }
}
