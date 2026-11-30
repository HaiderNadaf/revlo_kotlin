package com.revlo.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.revlo.app.ui.theme.Palette
import com.revlo.app.ui.theme.Radius
import com.revlo.app.ui.theme.Type
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

private val ITEM_HEIGHT = 48.dp
private const val VISIBLE = 5
private const val LOOPS = 400 // hours/minutes wrap around

/** iOS-style hour / minute / AM-PM wheels. `hour` is 0-23. */
@Composable
fun WheelTimePicker(hour: Int, minute: Int, onChange: (hour: Int, minute: Int) -> Unit) {
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    val isPm = hour >= 12
    val latestHour by rememberUpdatedState(hour)
    val latestMinute by rememberUpdatedState(minute)

    fun emit(newH12: Int = if (latestHour % 12 == 0) 12 else latestHour % 12, pm: Boolean = latestHour >= 12, m: Int = latestMinute) {
        val h24 = (newH12 % 12) + if (pm) 12 else 0
        onChange(h24, m)
    }

    Box(Modifier.fillMaxWidth().height(ITEM_HEIGHT * VISIBLE), contentAlignment = Alignment.Center) {
        // Selection band behind the centre row.
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(ITEM_HEIGHT)
                .background(Palette.surface, RoundedCornerShape(Radius.md)),
        )
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Wheel(values = (1..12).map { it.toString() }, selected = h12 - 1, loop = true, width = 72) { i -> emit(newH12 = i + 1) }
            Text(":", style = Type.hero.copy(fontSize = 32.sp))
            Wheel(values = (0..59).map { it.toString().padStart(2, '0') }, selected = minute, loop = true, width = 72) { i -> emit(m = i) }
            Wheel(values = listOf("AM", "PM"), selected = if (isPm) 1 else 0, loop = false, width = 72) { i -> emit(pm = i == 1) }
        }
    }
}

@Composable
private fun Wheel(values: List<String>, selected: Int, loop: Boolean, width: Int, onSelected: (Int) -> Unit) {
    val count = if (loop) values.size * LOOPS else values.size
    val start = if (loop) values.size * (LOOPS / 2) + selected else selected
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val itemPx = with(LocalDensity.current) { ITEM_HEIGHT.toPx() }
    val latestOnSelected by rememberUpdatedState(onSelected)

    // With 2 rows of padding above, the centred row is the first visible one.
    val centred by remember {
        derivedStateOf {
            state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > itemPx / 2) 1 else 0
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress to centred }
            .filter { !it.first }
            .distinctUntilChanged()
            .collect { (_, index) -> latestOnSelected(index % values.size) }
    }

    LazyColumn(
        state = state,
        flingBehavior = fling,
        contentPadding = PaddingValues(vertical = ITEM_HEIGHT * (VISIBLE / 2)),
        modifier = Modifier.width(width.dp).height(ITEM_HEIGHT * VISIBLE),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count) { i ->
            val distance = kotlin.math.abs(i - centred)
            Box(Modifier.height(ITEM_HEIGHT).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    values[i % values.size],
                    style = Type.hero.copy(
                        fontSize = if (distance == 0) 32.sp else 24.sp,
                        fontWeight = if (distance == 0) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontFamily = Type.numeric,
                        color = if (distance == 0) Palette.text else Palette.textFaint,
                    ),
                    modifier = Modifier.alpha(if (distance > 2) 0f else 1f),
                )
            }
        }
    }
}
