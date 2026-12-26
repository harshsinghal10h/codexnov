package com.chethan616.clearpdf.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chethan616.clearpdf.R
import com.chethan616.clearpdf.ui.AppViewModel
import com.chethan616.clearpdf.ui.LucideIcons
import com.chethan616.clearpdf.ui.OpenDocument
import com.chethan616.clearpdf.ui.glass.GlassCard
import com.chethan616.clearpdf.ui.glass.GlassCircle
import com.chethan616.clearpdf.ui.theme.Candy
import com.chethan616.clearpdf.ui.theme.ClearType
import com.chethan616.clearpdf.ui.theme.clear

@Composable
internal fun BoxScope.VoiceFollowCard(vm: AppViewModel, doc: OpenDocument) {
    val follower = vm.voiceFollower ?: return
    if (vm.voiceFollowDoc !== doc) return
    GlassCard(
        modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.speech_model_voice_follow_title), style = ClearType.Label, color = clear.ink)
                    Text(
                        if (follower.active) stringResource(R.string.speech_model_voice_follow_listening)
                        else stringResource(R.string.speech_model_voice_follow_paused),
                        style = ClearType.Caption,
                        color = if (follower.active) Candy.Mint else clear.inkSoft,
                    )
                }
                GlassCircle(
                    onClick = { vm.stopVoiceFollow() },
                    size = 36.dp,
                    label = stringResource(R.string.speech_model_voice_follow_stop),
                ) { Icon(LucideIcons.X, null, tint = clear.ink) }
            }
            val message = follower.problem ?: follower.transcript
            if (message.isNotBlank()) {
                Text(
                    message,
                    color = if (follower.problem != null) Candy.Tomato else clear.inkSoft,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVoiceFollowMatch(
    doc: OpenDocument,
    page: Int,
    rects: List<Float>,
) {
    var i = 0
    while (i + 3 < rects.size) {
        val a = doc.viewer.pageToScreen(page, rects[i], rects[i + 1])
        val b = doc.viewer.pageToScreen(page, rects[i + 2], rects[i + 3])
        drawRoundRect(
            Candy.Mint.copy(alpha = 0.48f),
            androidx.compose.ui.geometry.Offset(a.x - density, a.y - density),
            androidx.compose.ui.geometry.Size(b.x - a.x + 2f * density, b.y - a.y + 2f * density),
            androidx.compose.ui.geometry.CornerRadius(3f * density),
            blendMode = androidx.compose.ui.graphics.BlendMode.Multiply,
        )
        i += 4
    }
}
