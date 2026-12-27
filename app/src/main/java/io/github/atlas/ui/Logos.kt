package io.github.atlas.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.atlas.R

/** Signs of the transport companies. The order matters: the S-Bahn of Munich belongs to DB Regio but has its own sign. */
object Logos {
    private val all = listOf(
        "Südostbayernbahn" to R.drawable.logo_sob, "S-Bahn München" to R.drawable.logo_sbahnmuc, "S-Bahn Berlin" to R.drawable.logo_sbahnberlin, "Postbus" to R.drawable.logo_postbus,
        "OEBB|ÖBB|Österreichische Bundesbahnen" to R.drawable.logo_oebb, "Salzburg AG" to R.drawable.logo_salzburgag, "Salzburg(er)? Verkehr|\\bSVV\\b" to R.drawable.logo_svv, "WESTbahn" to R.drawable.logo_westbahn,
        "Bayerische Regiobahn|\\bBRB\\b" to R.drawable.logo_brb, "Regionalverkehr Oberbayern|\\bRVO?\\b.*Oberbayern" to R.drawable.logo_rvo, "Wiener Linien" to R.drawable.logo_wienerlinien,
        "(Straßenbahn|U-Bahn|Bus) München|\\bMVG\\b|Münchner Verkehrsgesellschaft" to R.drawable.logo_mvg, "\\bIVB\\b|Innsbrucker Verkehrsbetriebe" to R.drawable.logo_ivb, "Berliner Verkehrsbetriebe|\\bBVG\\b" to R.drawable.logo_bvg,
        "Linz (AG|Linien)" to R.drawable.logo_linz, "(Holding )?Graz Linien" to R.drawable.logo_graz, "Graz-Köflacher|\\bGKB\\b" to R.drawable.logo_gkb, "Ostdeutsche Eisenbahn|\\bODEG\\b" to R.drawable.logo_odeg,
        "\\bM[ÁA]V\\b" to R.drawable.logo_mav, "PKP Intercity" to R.drawable.logo_pkp, "Železničná spoločnosť|\\bZSSK\\b" to R.drawable.logo_zssk, "České dráhy" to R.drawable.logo_cd,
        "\\bSBB\\b|Schweizerische Bundesbahnen" to R.drawable.logo_sbb, "Trenitalia" to R.drawable.logo_trenitalia, "\\bNS\\b|Nederlandse Spoorwegen" to R.drawable.logo_ns, "Flix(Bus|Train)" to R.drawable.logo_flix,
        "Dr\\. ?Richard" to R.drawable.logo_richard, "^DB\\b|Deutsche Bahn" to R.drawable.logo_db,
    ).map { Regex(it.first) to it.second }

    fun of(company: String): Int? = all.firstOrNull { it.first.containsMatchIn(company) }?.second

    /** For a company without a sign here: its first letters. */
    fun letters(company: String) = company.split(' ', '-', '/').filter { it.firstOrNull()?.isUpperCase() == true && it !in setOf("GmbH", "AG", "KG", "Co") }.take(2).joinToString("") { it.take(1) }
}

/** The sign always stands on white, as the companies draw it, also in the dark theme. */
@Composable
fun CompanySign(company: String, height: Dp = 22.dp) {
    val id = Logos.of(company); val s = MaterialTheme.colorScheme
    if (id != null) Box(Modifier.height(height).clip(RoundedCornerShape(7.dp)).background(Color.White).padding(horizontal = 6.dp, vertical = 3.dp), Alignment.Center) { Image(painterResource(id), company, Modifier.heightIn(max = height - 6.dp).widthIn(max = 78.dp), contentScale = ContentScale.Fit) }
    else Logos.letters(company).takeIf { it.isNotEmpty() }?.let { Box(Modifier.height(height).clip(RoundedCornerShape(7.dp)).background(s.surfaceContainerHighest).padding(horizontal = 7.dp), Alignment.Center) { Text(it, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = s.onSurface) } }
}