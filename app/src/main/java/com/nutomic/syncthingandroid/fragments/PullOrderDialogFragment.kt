package com.nutomic.syncthingandroid.fragments

import android.app.Dialog
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import com.nutomic.syncthingandroid.R
import com.nutomic.syncthingandroid.theme.ApplicationTheme

/**
 * Lets the user choose the order in which files of a folder are pulled.
 * The selection is delivered as a fragment result if the user confirms the dialog.
 */
class PullOrderDialogFragment : DialogFragment() {

    private var selectedOrder by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = savedInstanceState ?: requireArguments()
        // Syncthing uses "random" if no order is configured.
        selectedOrder = state.getString(KEY_PULL_ORDER).orEmpty().ifEmpty { PullOrder.RANDOM.value }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PULL_ORDER, selectedOrder)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return Dialog(requireContext()).apply {
            setContentView(
                ComposeView(context).apply {
                    setContent {
                        ApplicationTheme {
                            PullOrderDialog(
                                selectedOrder = selectedOrder,
                                onSelect = { selectedOrder = it },
                                onConfirm = ::saveAndDismiss,
                                onCancel = ::dismiss,
                            )
                        }
                    }
                }
            )
        }
    }

    private fun saveAndDismiss() {
        setFragmentResult(REQUEST_KEY, Bundle().apply { putString(KEY_PULL_ORDER, selectedOrder) })
        dismiss()
    }

    companion object {
        const val REQUEST_KEY = "PullOrderDialog"
        const val KEY_PULL_ORDER = "pull_order"

        @JvmStatic
        fun newInstance(pullOrder: String?) = PullOrderDialogFragment().apply {
            arguments = Bundle().apply { putString(KEY_PULL_ORDER, pullOrder) }
        }
    }
}

private enum class PullOrder(
    val value: String,
    @param:StringRes val title: Int,
) {
    RANDOM("random", R.string.pull_order_type_random),
    ALPHABETIC("alphabetic", R.string.pull_order_type_alphabetic),
    SMALLEST_FIRST("smallestFirst", R.string.pull_order_type_smallestFirst),
    LARGEST_FIRST("largestFirst", R.string.pull_order_type_largestFirst),
    OLDEST_FIRST("oldestFirst", R.string.pull_order_type_oldestFirst),
    NEWEST_FIRST("newestFirst", R.string.pull_order_type_newestFirst),
}

@Composable
private fun PullOrderDialog(
    selectedOrder: String,
    onSelect: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.pull_order)) },
        text = {
            Column(
                Modifier
                    .selectableGroup()
                    .verticalScroll(rememberScrollState())
            ) {
                PullOrder.entries.forEach { order ->
                    PullOrderItem(
                        order = order,
                        selected = order.value == selectedOrder,
                        onClick = { onSelect(order.value) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun PullOrderItem(
    order: PullOrder,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp),
    ) {
        // The whole row is clickable.
        RadioButton(selected = selected, onClick = null)
        Text(
            text = stringResource(order.title),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}
