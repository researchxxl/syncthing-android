package com.nutomic.syncthingandroid.log

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nutomic.syncthingandroid.R
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    logType: LogType,
    logText: String?,
    onLogTypeChanged: (LogType) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val menuIconAngle by animateFloatAsState(if (menuExpanded) 180f else 0f)
    val menuItemFocusRequester = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(menuExpanded) {
        if (menuExpanded) {
            menuItemFocusRequester.requestFocus()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            modifier = Modifier
                                .offset(x = (-12).dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(
                                    role = Role.DropdownList,
                                ) { menuExpanded = true }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(logType.titleRes))
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.rotate(menuIconAngle),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            modifier = Modifier.widthIn(min = 150.dp),
                            shape = RoundedCornerShape(16.dp),
                            containerColor = colors.surfaceContainerLow,
                        ) {
                            LogType.entries.forEachIndexed { index, type ->
                                val isSelected = logType == type
                                if (index != 0) Spacer(Modifier.height(4.dp))
                                DropdownMenuItem(
                                    text = { Text(stringResource(type.titleRes)) },
                                    trailingIcon = {
                                        if (isSelected) {
                                            Icon(
                                                modifier = Modifier.size(20.dp),
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                            )
                                        }
                                    },
                                    onClick = {
                                        onLogTypeChanged(type)
                                        menuExpanded = false
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (isSelected) colors.tertiaryContainer
                                            else Color.Transparent
                                        )
                                        .semantics { selected = isSelected }
                                        .then(
                                            if (isSelected) Modifier.focusRequester(focusRequester = menuItemFocusRequester)
                                            else Modifier
                                        ),
                                    colors = if (isSelected) {
                                        MenuDefaults.itemColors(
                                            textColor = colors.onTertiaryContainer,
                                            trailingIconColor = colors.onTertiaryContainer,
                                        )
                                    } else MenuDefaults.itemColors(),
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(id = R.string.back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.refresh),
                        )
                    }
                    IconButton(onClick = onShare, enabled = logText != null) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = stringResource(R.string.share_log_file),
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        Box(Modifier.padding(paddingValues).fillMaxSize()) {
            when (logText) {
                null -> {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.retrieving_logs),
                            modifier = Modifier.padding(top = 16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    val scope = rememberCoroutineScope()
                    var logFocused by remember { mutableStateOf(false) }
                    val scrollState = rememberScrollState()
                    val scrollStep = with(LocalDensity.current) { 96.dp.toPx() }

                    LaunchedEffect(logText) {
                        scrollState.scrollTo(scrollState.maxValue)
                    }

                    Column(
                        modifier = Modifier.fillMaxSize()
                            .onFocusChanged { logFocused = it.isFocused }
                            .border(2.dp, if (logFocused) colors.primary else Color.Transparent)
                            .onKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (event.key) {
                                    Key.DirectionUp -> {
                                        if (scrollState.value == 0) false
                                        else {
                                            scope.launch { scrollState.scrollBy(-scrollStep) }
                                            true
                                        }
                                    }
                                    Key.DirectionDown -> {
                                        scope.launch { scrollState.scrollBy(scrollStep) }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        SelectionContainer {
                            Text(
                                text = logText,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
