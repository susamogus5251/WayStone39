package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.ui.theme.LocalWayStoneIsDark

enum class WayStoneIcon(
    @DrawableRes val lightRes: Int,
    @DrawableRes val darkRes: Int
) {
    GIRO(R.drawable.ic_ws_giro_light, R.drawable.ic_ws_giro_dark),
    SCANSIONE(R.drawable.ic_ws_scansione_light, R.drawable.ic_ws_scansione_dark),
    CODICI(R.drawable.ic_ws_codici_light, R.drawable.ic_ws_codici_dark),
    GHIACCIO(R.drawable.ic_ws_ghiaccio_light, R.drawable.ic_ws_ghiaccio_dark),
    STORICO(R.drawable.ic_ws_storico_light, R.drawable.ic_ws_storico_dark),
    RUBRICA(R.drawable.ic_ws_rubrica_light, R.drawable.ic_ws_rubrica_dark),
    TUTORIAL(R.drawable.ic_ws_tutorial_light, R.drawable.ic_ws_tutorial_dark),
    ROAD_PIN(R.drawable.ic_ws_road_pin_light, R.drawable.ic_ws_road_pin_dark),
    FERMATA_PIN(R.drawable.ic_ws_fermata_pin_light, R.drawable.ic_ws_fermata_pin_dark),
    CODE_BTN(R.drawable.ic_ws_code_btn_light, R.drawable.ic_ws_code_btn_dark),
    CAMERA(R.drawable.ic_ws_camera_light, R.drawable.ic_ws_camera_dark),
    GALLERY(R.drawable.ic_ws_gallery_light, R.drawable.ic_ws_gallery_dark),
    LIST(R.drawable.ic_ws_list_light, R.drawable.ic_ws_list_dark),
    AVVIA(R.drawable.ic_ws_avvia_light, R.drawable.ic_ws_avvia_dark),
    VOCE(R.drawable.ic_ws_voce_light, R.drawable.ic_ws_voce_dark),
    ONLINE(R.drawable.ic_ws_online_light, R.drawable.ic_ws_online_dark),
    MASCOT_PLUS(R.drawable.ic_ws_mascot_plus_light, R.drawable.ic_ws_mascot_plus_dark),
    PACCO(R.drawable.ic_ws_pacco_light, R.drawable.ic_ws_pacco_dark),
    RACCOMANDATA(R.drawable.ic_ws_raccomandata_light, R.drawable.ic_ws_raccomandata_dark),
    GPS(R.drawable.ic_ws_gps_light, R.drawable.ic_ws_gps_dark)
}

@Composable
fun WayStoneArtIcon(
    icon: WayStoneIcon,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val isDark = LocalWayStoneIsDark.current
    Image(
        painter = painterResource(id = if (isDark) icon.darkRes else icon.lightRes),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier
    )
}
