package com.lostf1sh.pixelplayeross.presentation.navidrome.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeLoginError
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicServerType
import com.lostf1sh.pixelplayeross.presentation.components.CloudLibraryPickerItem
import com.lostf1sh.pixelplayeross.presentation.components.CloudLibraryPickerSheet
import com.lostf1sh.pixelplayeross.presentation.components.ConnectedToggleButtonRow
import com.lostf1sh.pixelplayeross.presentation.navidrome.subsonicFeatureSummary
import com.lostf1sh.pixelplayeross.presentation.navidrome.subsonicServerLabel
import com.lostf1sh.pixelplayeross.presentation.navidrome.toMessage
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import com.lostf1sh.pixelplayeross.ui.theme.PixelPlayerTheme
import com.lostf1sh.pixelplayeross.data.preferences.InterfaceAppearance
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreferencesRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import androidx.compose.material3.SnackbarDuration
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@AndroidEntryPoint
class NavidromeLoginActivity : ComponentActivity() {
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.lostf1sh.pixelplayeross.utils.AppLocaleManager.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appearance by themePreferencesRepository.interfaceAppearanceFlow.collectAsStateWithLifecycle(initialValue = InterfaceAppearance())
            PixelPlayerTheme(interfaceAppearance = appearance) {
                NavidromeLoginScreen(onClose = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NavidromeLoginScreen(
    viewModel: NavidromeLoginViewModel = hiltViewModel(),
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val loginState by viewModel.state.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val usesApiKey = form.authMethod == NavidromeAuthMethod.API_KEY
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current

    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var pendingLocalNetworkLogin by remember {
        mutableStateOf<Triple<String, String, String>?>(null)
    }
    var localNetworkPermissionDenied by remember { mutableStateOf(false) }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pendingLogin = pendingLocalNetworkLogin
        pendingLocalNetworkLogin = null
        if (granted && pendingLogin != null) {
            viewModel.login(pendingLogin.first, pendingLogin.second, pendingLogin.third)
        } else if (!granted) {
            localNetworkPermissionDenied = true
        }
    }

    LaunchedEffect(localNetworkPermissionDenied) {
        if (localNetworkPermissionDenied) {
            snackbarHostState.showSnackbar(
                context.getString(R.string.auth_local_network_permission_denied)
            )
            localNetworkPermissionDenied = false
        }
    }

    LaunchedEffect(loginState) {
        when (val state = loginState) {
            is NavidromeLoginState.Success -> {
                Toast.makeText(
                    context,
                    context.getString(R.string.toast_welcome_user, state.account.displayName),
                    Toast.LENGTH_SHORT
                ).show()
                onClose()
            }
            is NavidromeLoginState.Error -> {
                snackbarHostState.showSnackbar(
                    message = state.error.toMessage(resources),
                    duration = if (state.error.isCredentialRejection) SnackbarDuration.Long else SnackbarDuration.Short
                )
                viewModel.clearError()
            }
            else -> Unit
        }
    }

    (loginState as? NavidromeLoginState.SelectLibraries)?.let { selectState ->
        CloudLibraryPickerSheet(
            items = remember(selectState.musicFolders) {
                selectState.musicFolders.map { folder ->
                    CloudLibraryPickerItem(
                        id = folder.id,
                        name = folder.name,
                        selectable = true
                    )
                }.toImmutableList()
            },
            onConfirm = { viewModel.confirmLibrarySelection(it) },
            onDismiss = { viewModel.skipLibrarySelection() }
        )
    }

    val isLoading = loginState is NavidromeLoginState.Loading
    val canConnect = serverUrl.isNotBlank() && password.isNotBlank() && (usesApiKey || username.isNotBlank())
    val inputShape = AbsoluteSmoothCornerShape(18.dp, 60)
    val onServerUrlChange = { url: String ->
        serverUrl = url
        val localNetworkBlocked = Build.VERSION.SDK_INT >= 37 &&
            NavidromeCredentials(url, "", "").requiresLocalNetworkAccess &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_LOCAL_NETWORK
            ) != PackageManager.PERMISSION_GRANTED
        viewModel.onServerUrlChanged(url, canProbe = !localNetworkBlocked)
    }
    val connect = {
        focusManager.clearFocus()
        val credentials = NavidromeCredentials(serverUrl, username, password)
        val permissionMissing = Build.VERSION.SDK_INT >= 37 &&
            credentials.requiresLocalNetworkAccess &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_LOCAL_NETWORK
            ) != PackageManager.PERMISSION_GRANTED

        if (permissionMissing) {
            pendingLocalNetworkLogin = Triple(serverUrl, username, password)
            localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            viewModel.login(serverUrl, username, password)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.auth_navidrome_title),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    FilledIconButton(
                        modifier = Modifier.padding(start = 6.dp),
                        onClick = onClose,
                        enabled = !isLoading,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.auth_cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.Surface(
                    shape = CircleShape,
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(64.dp),
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = R.drawable.ic_navidrome),
                            contentDescription = stringResource(R.string.cd_navidrome_logo),
                            tint = androidx.compose.ui.graphics.Color.Unspecified,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(24.dp))

                androidx.compose.material3.Surface(
                    shape = CircleShape,
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(64.dp),
                    tonalElevation = 2.dp,
                    shadowElevation = 2.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(id = R.drawable.ic_subsonic),
                            contentDescription = stringResource(R.string.cd_subsonic_logo),
                            tint = androidx.compose.ui.graphics.Color.Unspecified,
                            modifier = Modifier.size(42.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.auth_navidrome_title),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = stringResource(R.string.auth_navidrome_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            Card(
                shape = AbsoluteSmoothCornerShape(20.dp, 60),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.auth_navidrome_info_card),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = RoundedSans
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = AbsoluteSmoothCornerShape(28.dp, 60),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp)
                ) {
                    Text(
                        text = stringResource(R.string.auth_connection_details),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = stringResource(R.string.auth_connection_details_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = RoundedSans,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    ExpressiveLoginField(
                        value = serverUrl,
                        onValueChange = onServerUrlChange,
                        label = stringResource(R.string.auth_server_url),
                        placeholder = stringResource(R.string.auth_navidrome_server_placeholder),
                        supportingText = stringResource(R.string.auth_navidrome_server_url_hint),
                        leadingIcon = Icons.Rounded.CloudQueue,
                        enabled = !isLoading,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        shape = inputShape
                    )

                    ServerProbeStatus(
                        probe = form.probe,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    AuthMethodSelector(
                        methods = form.authMethods,
                        selected = form.authMethod,
                        isLms = form.detectedCapabilities?.serverType == SubsonicServerType.LMS,
                        onSelect = { if (!isLoading) viewModel.selectAuthMethod(it) }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    ExpressiveLoginField(
                        value = username,
                        onValueChange = { username = it },
                        label = stringResource(
                            if (usesApiKey) R.string.navidrome_username_optional else R.string.auth_username
                        ),
                        placeholder = stringResource(R.string.auth_username_placeholder_admin),
                        supportingText = stringResource(R.string.auth_navidrome_username_hint),
                        leadingIcon = Icons.Rounded.Person,
                        enabled = !isLoading,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) }
                        ),
                        shape = inputShape
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    ExpressiveLoginField(
                        value = password,
                        onValueChange = { password = it },
                        label = stringResource(
                            if (usesApiKey) R.string.navidrome_auth_method_api_key else R.string.auth_password
                        ),
                        placeholder = stringResource(
                            if (usesApiKey) R.string.navidrome_api_key_placeholder else R.string.auth_password_placeholder
                        ),
                        supportingText = if (usesApiKey) null else stringResource(R.string.auth_navidrome_password_hint),
                        leadingIcon = if (usesApiKey) Icons.Rounded.Key else Icons.Rounded.Lock,
                        enabled = !isLoading,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (canConnect && !isLoading) {
                                    connect()
                                }
                            }
                        ),
                        trailingContent = {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                enabled = !isLoading
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = stringResource(
                                        when {
                                            usesApiKey && passwordVisible -> R.string.navidrome_hide_api_key
                                            usesApiKey -> R.string.navidrome_show_api_key
                                            passwordVisible -> R.string.auth_hide_password
                                            else -> R.string.auth_show_password
                                        }
                                    )
                                )
                            }
                        },
                        shape = inputShape
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    FilledTonalButton(
                        onClick = {
                            if (serverUrl.isBlank()) {
                                serverUrl = "http://"
                            }
                        },
                        enabled = !isLoading && serverUrl.isBlank(),
                        shape = inputShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.auth_prefill_http),
                            fontFamily = RoundedSans,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = connect,
                enabled = !isLoading && canConnect,
                shape = AbsoluteSmoothCornerShape(18.dp, 60),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (isLoading) {
                    LoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.auth_connecting), fontFamily = RoundedSans)
                } else {
                    Text(stringResource(R.string.auth_connect), fontFamily = RoundedSans, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.auth_navidrome_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = RoundedSans
            )

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

/** Detected server type, version and features under the URL field; nothing before a URL is typed. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServerProbeStatus(
    probe: NavidromeServerProbeState,
    modifier: Modifier = Modifier
) {
    val resources = LocalResources.current
    when (probe) {
        NavidromeServerProbeState.Idle -> Unit
        NavidromeServerProbeState.Probing -> Row(
            modifier = modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LoadingIndicator(modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.navidrome_probe_detecting),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        is NavidromeServerProbeState.Detected -> {
            val label = remember(probe, resources) { subsonicServerLabel(probe.capabilities, resources) }
            val features = remember(probe, resources) { subsonicFeatureSummary(probe.capabilities, resources) }
            ProbeStatusRow(
                icon = Icons.Rounded.CheckCircle,
                iconTint = MaterialTheme.colorScheme.primary,
                title = label,
                body = features,
                modifier = modifier
            )
        }
        is NavidromeServerProbeState.Failed -> {
            val message = when (probe.error) {
                NavidromeLoginError.NotSubsonicServer,
                NavidromeLoginError.Unreachable,
                NavidromeLoginError.SecureConnectionFailed,
                is NavidromeLoginError.InvalidServerUrl -> probe.error.toMessage(resources)
                else -> stringResource(R.string.navidrome_probe_failed)
            }
            ProbeStatusRow(
                icon = Icons.Rounded.ErrorOutline,
                iconTint = MaterialTheme.colorScheme.error,
                title = null,
                body = message,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun ProbeStatusRow(
    icon: ImageVector,
    iconTint: Color,
    title: String?,
    body: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = RoundedSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Token / Password / API key, with a hint explaining the selected method. */
@Composable
private fun AuthMethodSelector(
    methods: ImmutableList<NavidromeAuthMethod>,
    selected: NavidromeAuthMethod,
    isLms: Boolean,
    onSelect: (NavidromeAuthMethod) -> Unit
) {
    val tokenLabel = stringResource(R.string.navidrome_auth_method_token)
    val passwordLabel = stringResource(R.string.navidrome_auth_method_password)
    val apiKeyLabel = stringResource(R.string.navidrome_auth_method_api_key)
    val labels = remember(methods, tokenLabel, passwordLabel, apiKeyLabel) {
        methods.map { method ->
            when (method) {
                NavidromeAuthMethod.TOKEN -> tokenLabel
                NavidromeAuthMethod.PASSWORD -> passwordLabel
                NavidromeAuthMethod.API_KEY -> apiKeyLabel
            }
        }.toImmutableList()
    }
    Column {
        Text(
            text = stringResource(R.string.navidrome_auth_method_label),
            style = MaterialTheme.typography.labelLarge,
            fontFamily = RoundedSans,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )
        ConnectedToggleButtonRow(
            labels = labels,
            selectedIndex = methods.indexOf(selected),
            onSelect = { index -> onSelect(methods[index]) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(
                when (selected) {
                    NavidromeAuthMethod.TOKEN -> R.string.navidrome_auth_method_token_hint
                    NavidromeAuthMethod.PASSWORD -> R.string.navidrome_auth_method_password_hint
                    NavidromeAuthMethod.API_KEY -> if (isLms) {
                        R.string.navidrome_auth_method_api_key_lms_hint
                    } else {
                        R.string.navidrome_auth_method_api_key_hint
                    }
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = RoundedSans,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 6.dp)
        )
    }
}

@Composable
private fun ExpressiveLoginField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    supportingText: String?,
    leadingIcon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingContent: @Composable (() -> Unit)? = null,
    shape: AbsoluteSmoothCornerShape
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        shape = shape,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            fontFamily = RoundedSans
        ),
        label = {
            Text(
                text = label,
                fontFamily = RoundedSans
            )
        },
        placeholder = {
            Text(
                text = placeholder,
                fontFamily = RoundedSans
            )
        },
        supportingText = supportingText?.let { text ->
            {
                Text(
                    text = text,
                    fontFamily = RoundedSans
                )
            }
        },
        leadingIcon = {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        trailingIcon = trailingContent,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent
        )
    )
}

@Composable
private fun Surface(
    shape: androidx.compose.ui.graphics.Shape,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    androidx.compose.material3.Surface(
        shape = shape,
        color = color,
        modifier = modifier,
        content = content
    )
}
