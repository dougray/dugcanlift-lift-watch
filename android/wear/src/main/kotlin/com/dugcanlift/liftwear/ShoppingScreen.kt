package com.dugcanlift.liftwear

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import com.dugcanlift.liftkit.WatchShoppingList

/**
 * The phone's shopping list, by aisle, with ticks (LIFT Link version 6). The headings and every line
 * come from the phone; this screen only shows them and ticks them. The words are Doug's, approved
 * 2026-11-30, and the empty one is the phone's own.
 */
@Composable fun ShoppingScreen(store: ShoppingStore, onToggle: (String) -> Unit) {
    val held by store.list.collectAsState()
    val list = rememberScalingLazyListState()
    Scaffold(timeText = { TimeText() }, positionIndicator = { PositionIndicator(scalingLazyListState = list) }) {
        ScalingLazyColumn(modifier = Modifier.fillMaxSize(), state = list) {
            item { ListHeader { Text(stringResource(R.string.shopping)) } }
            when (val state = held.state) {
                WatchShoppingList.State.NoList -> item { Message(stringResource(R.string.shopping_no_list)) }
                WatchShoppingList.State.Empty -> item { Message(stringResource(R.string.shopping_nothing_to_buy)) }
                is WatchShoppingList.State.Lines -> state.snapshot.sections.forEach { section ->
                    item(key = "aisle:${section.aisle}") {
                        ListHeader { Text(section.heading, color = DclColors.Accent2) }
                    }
                    items(section.lines, key = { "line:${it.key}" }) { line ->
                        val under = listOf(line.amounts, line.note.orEmpty()).filter { it.isNotBlank() }
                        ToggleChip(
                            checked = line.ticked,
                            onCheckedChange = { onToggle(line.key) },
                            label = { Text(line.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            secondaryLabel = if (under.isEmpty()) null else {
                                { Text(under.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            },
                            toggleControl = {
                                Icon(
                                    imageVector = ToggleChipDefaults.checkboxIcon(checked = line.ticked),
                                    contentDescription = null,
                                )
                            },
                            colors = ToggleChipDefaults.toggleChipColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable private fun Message(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        color = DclColors.Muted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
