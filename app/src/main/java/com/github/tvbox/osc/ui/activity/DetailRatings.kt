package com.github.tvbox.osc.ui.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.R
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.KV
import com.github.tvbox.osc.util.ratings.RatingsApi
import com.github.tvbox.osc.util.ratings.RatingsRepository
import com.github.tvbox.osc.util.ratings.RatingsStore
import com.github.tvbox.osc.util.ratings.TraktAuth

/**
 * 详情页评分条。
 *
 * 和上一版的区别（这就是「填了 MDBList Key 也不出分」的修法）：
 *  - 不再要求先有 TMDB 详情。没有 TMDB Key / 没匹配上时，用片名去 Trakt、
 *    MDBList 里搜编号，照样能出分。
 *  - Trakt 分数有独立通道（Trakt 公开接口，用 Yumilo 那个应用 ID），
 *    MDBList 里没有 Trakt 项时也能单独显示。
 *  - 拿不到分时给一句原因（Key 无效 / 连不上 / 没这部片），不再是纯空白。
 */
@Composable
internal fun RatingSection(name: String?, altName: String?, year: Int) {
    val mdblistEnabled = KV.get(HawkConfig.RATING_MDBLIST_ENABLED, false)
    val mdblistKey = KV.get(HawkConfig.RATING_MDBLIST_KEY, "")
    val traktEnabled = KV.get(HawkConfig.RATING_TRAKT_ENABLED, true)
    if (!mdblistEnabled && !traktEnabled) return
    if (name.isNullOrBlank()) return
    if (mdblistEnabled && mdblistKey.isBlank() && !traktEnabled) return

    val context = LocalContext.current
    val detail = rememberTmdbDetail(name, altName, year)
    // TMDB 详情有没有都要往下走：没有就用片名搜编号
    val cacheKey = "ratings:v2:" + name.trim().lowercase() + "|" + year
    val store = remember { RatingsStore.get(context) }
    var outcome by remember(cacheKey) {
        mutableStateOf(
            store.getByKey(cacheKey)?.let { RatingsRepository.Outcome(it) }
        )
    }

    LaunchedEffect(cacheKey, mdblistKey, mdblistEnabled, traktEnabled, detail?.id) {
        val cached = store.getByKey(cacheKey)
        if (cached != null && cached.isNotEmpty()) {
            outcome = RatingsRepository.Outcome(cached)
            return@LaunchedEffect
        }
        val loaded = RatingsRepository.load(
            context = context,
            title = name,
            altTitle = altName,
            year = year,
            detail = detail,
            mdblistEnabled = mdblistEnabled,
            mdblistKey = mdblistKey,
            traktEnabled = traktEnabled,
        )
        store.putByKey(cacheKey, loaded.ratings)
        outcome = loaded
    }

    val ratings = outcome?.ratings.orEmpty()
    val notice = outcome?.notice.orEmpty()
    if (ratings.isEmpty() && notice.isBlank()) return

    // 这一排现在挂在详情头部（标题下面），文字色跟随头部（竖屏是正文色，横屏叠在海报上是白/黑）
    val contentColor = LocalContentColor.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        if (ratings.isEmpty()) {
            Text(
                text = notice,
                color = contentColor.copy(alpha = 0.7f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            // Yumilo 的排法：一排「来源图标 + 分数」居中对齐，组与组间留 16dp，没有底色胶囊
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ratings.forEach { rating ->
                    RatingItem(rating)
                }
            }
        }
        if (ratings.isNotEmpty() && !TraktAuth.account(context)?.valid.orFalse() && traktEnabled) {
            // 没绑 Trakt 时给一句很轻的提示，不挡内容
            Text(
                text = stringResource(R.string.rating_trakt_bind_hint),
                color = contentColor.copy(alpha = 0.7f),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        }
    }
}

private fun Boolean?.orFalse(): Boolean = this == true

/**
 * 单个评分项，对齐 Yumilo：18dp 图标 + 4dp 间隔 + 13sp 中等字重分数。
 */
@Composable
private fun RatingItem(rating: RatingsApi.Rating) {
    val contentColor = LocalContentColor.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        RatingBrandIcon(rating.platform)
        Text(
            text = rating.value,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}
