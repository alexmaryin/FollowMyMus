package io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import followmymus.composeapp.generated.resources.Res
import followmymus.composeapp.generated.resources.account_danger_zone_title
import followmymus.composeapp.generated.resources.account_delete_account
import followmymus.composeapp.generated.resources.remove_account
import io.github.alexmaryin.followmymus.screens.commonUi.SoftCornerBlock
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.PreferencesItem
import io.github.alexmaryin.followmymus.screens.mainScreen.pages.account.domain.models.TrailingIconType
import org.jetbrains.compose.resources.stringResource

@Composable
fun DangerZoneGroup(
    isExpanded: Boolean,
    onHeaderClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    GroupCaption(stringResource(Res.string.account_danger_zone_title))

    SoftCornerBlock {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onHeaderClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.account_danger_zone_title),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
        }
        AnimatedVisibility(visible = isExpanded) {
            PreferenceListItem(
                item = PreferencesItem(
                    text = stringResource(Res.string.account_delete_account),
                    leadingIconRes = Res.drawable.remove_account,
                    type = TrailingIconType.FORWARD,
                    onClick = onDeleteClick,
                )
            )
        }
    }
}
