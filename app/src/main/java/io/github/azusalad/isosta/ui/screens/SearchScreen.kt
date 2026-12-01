package io.github.azusalad.isosta.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.azusalad.isosta.model.IsostaUser
import io.github.azusalad.isosta.ui.components.TextMessageScreen
import io.github.azusalad.isosta.ui.components.UserCard

@Composable
fun SearchScreen(
    isostaSearchUiState: IsostaSearchUiState,
    onKeyboardDone: (String) -> Unit,
    onUserButtonClicked: (IsostaUser) -> Unit,
    onRedirectHandled: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // Switch statement shows different things depending on the IsostaSearchUiState
    when (isostaSearchUiState) {
        is IsostaSearchUiState.Empty -> SearchColumn(
            userList = arrayListOf<IsostaUser>(),
            onKeyboardDone = onKeyboardDone,
            onUserButtonClicked = onUserButtonClicked
        )
        is IsostaSearchUiState.Loading -> SearchColumn(
            userList = arrayListOf<IsostaUser>(),
            onKeyboardDone = onKeyboardDone,
            onUserButtonClicked = onUserButtonClicked,
            text = "Searching..."
        )
        is IsostaSearchUiState.Success -> SearchColumn(
            userList = isostaSearchUiState.userList,
            onKeyboardDone = onKeyboardDone,
            onUserButtonClicked = onUserButtonClicked,
            // imginn shows a "Content Not Found" page when nothing matches, which
            // results in an empty list here.  Tell the user instead of showing a
            // blank screen.
            showNoResults = isostaSearchUiState.userList.isEmpty(),
        )
        // The search matched exactly one user and imginn redirected straight to
        // the profile.  Open the profile screen directly instead of showing a
        // single search result.  Show a loading column in the meantime.
        is IsostaSearchUiState.RedirectToProfile -> {
            LaunchedEffect(isostaSearchUiState.user.profileLink) {
                onUserButtonClicked(isostaSearchUiState.user)
                onRedirectHandled()
            }
            SearchColumn(
                userList = arrayListOf<IsostaUser>(),
                onKeyboardDone = onKeyboardDone,
                onUserButtonClicked = onUserButtonClicked,
                text = "Opening profile..."
            )
        }
        is IsostaSearchUiState.Error ->SearchColumn(
            userList = arrayListOf<IsostaUser>(),
            onKeyboardDone = onKeyboardDone,
            onUserButtonClicked = onUserButtonClicked,
            text = "There was a error making the search:\n\n" + isostaSearchUiState.errorString
        )
    }
}

@Composable
fun SearchColumn(
    userList: List<IsostaUser>,
    onKeyboardDone: (String) -> Unit,
    onUserButtonClicked: (IsostaUser) -> Unit,
    text: String = "",
    showNoResults: Boolean = false,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable {mutableStateOf("")}
    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth().padding(8.dp)
        ) {
            TextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search for a user") },
                singleLine = true,
                keyboardOptions = KeyboardOptions.Default.copy(
                    imeAction = ImeAction.Done  // When this is search the search is not made?
                ),
                keyboardActions = KeyboardActions(
                    onDone = { onKeyboardDone(query) }
                ),
                modifier = Modifier.padding(
                    top = 0.dp,
                    bottom = 0.dp,
                    start = 0.dp,
                    end = 4.dp
                )
            )
            FloatingActionButton(
                onClick = { onKeyboardDone(query) },
                modifier = Modifier.padding(
                    top = 0.dp,
                    bottom = 0.dp,
                    start = 4.dp,
                    end = 0.dp
                )
            ) {
                Icon(Icons.Default.Search, "Search Button")
            }
        }
        if (text == "") {
            if (showNoResults) {
                NoResultsMessage(modifier = Modifier.fillMaxSize())
            } else {
                LazyColumn(modifier = modifier) {
                    items(userList) { isostaUser ->
                        UserCard(
                            user = isostaUser,
                            onUserButtonClicked = onUserButtonClicked
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
        else {
            TextMessageScreen(text = text, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun NoResultsMessage(modifier: Modifier = Modifier) {
    val imginnUrl = "https://imginn.com"
    val uriHandler = LocalUriHandler.current
    val linkColor = MaterialTheme.colorScheme.primary
    val annotatedText = buildAnnotatedString {
        append("No results found.\n\n")
        append("Make sure the account you are searching for actually exists on ")
        pushStringAnnotation(tag = "URL", annotation = imginnUrl)
        withStyle(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline
            )
        ) {
            append(imginnUrl)
        }
        pop()
        append(".")
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.padding(16.dp)
    ) {
        ClickableText(
            text = annotatedText,
            style = MaterialTheme.typography.bodyLarge.copy(
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            ),
            onClick = { offset ->
                annotatedText.getStringAnnotations(tag = "URL", start = offset, end = offset)
                    .firstOrNull()?.let { uriHandler.openUri(it.item) }
            }
        )
    }
}

@Preview
@Composable
fun SearchScreenPreview() {
    val yui = "https://avatars.githubusercontent.com/u/68360714?v=4"
    val userList = arrayListOf<IsostaUser>()
    userList.add(
        IsostaUser(
            profilePicture = yui,
            profileName = "Yui",
            profileHandle = "@yui",
            profileLink = "",
        )
    )
    userList.add(
        IsostaUser(
            profilePicture = yui,
            profileName = "Yui2",
            profileHandle = "@yui2",
            profileLink = "",
        )
    )
    SearchColumn(
        userList = userList,
        onKeyboardDone = {},
        onUserButtonClicked = {},
        text = "Loading"
    )
}
