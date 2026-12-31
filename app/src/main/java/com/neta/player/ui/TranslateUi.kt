package com.neta.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.data.LyricTranslate
import java.util.Locale

private const val CODES = "id,en,ja,ko,zh-CN,zh-TW,ar,es,fr,de,it,pt,ru,hi,th,vi,ms,jv,su,tl,af,sq,am,hy,as,ay,az,bm,eu,be,bn,bho,bs,bg,ca,ceb,ny,co,hr,cs,da,dv,doi,nl,eo,et,ee,fi,fy,gl,ka,el,gn,gu,ht,ha,haw,iw,hmn,hu,is,ig,ilo,ga,kn,kk,km,rw,gom,kri,ku,ckb,ky,lo,la,lv,ln,lt,lg,lb,mk,mai,mg,ml,mt,mi,mr,mni-Mtei,lus,mn,my,ne,no,or,om,ps,fa,pl,pa,qu,ro,sm,sa,gd,nso,sr,st,sn,sd,si,sk,sl,so,sw,sv,tg,ta,tt,te,ti,ts,tr,tk,ak,uk,ur,ug,uz,cy,xh,yi,yo,zu"

private fun languageName(code: String): String {
    val name = Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH)
    return if (name.equals(code, true)) code else name
}

// Teks terjemahan di bawah baris lirik asli.
@Composable
internal fun Translated(text: String, align: Int, active: Boolean) {
    val result = LyricTranslate.lines[text.trim()] ?: return
    Text(
        result,
        color = Color.White.copy(alpha = if (active) 0.85f else 0.35f),
        fontSize = 17.sp,
        lineHeight = 22.sp,
        textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start },
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}

@Composable
internal fun TranslateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val all = remember { CODES.split(",").map { it to languageName(it) } }
    val shown = listOf("" to "Off") + all.filter { it.second.contains(query, true) || it.first.equals(query, true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Translate lyrics") },
        text = {
            Column(Modifier.heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search language") }, modifier = Modifier.fillMaxWidth()
                )
                LazyColumn {
                    items(shown) { (code, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                LyricTranslate.choose(context, code)
                                onDismiss()
                            }.padding(vertical = 10.dp)
                        ) {
                            RadioButton(selected = LyricTranslate.lang == code, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(name)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
