package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.example.ui.InvestmentViewModel
import com.example.ui.AuthState
import com.example.ui.ConnectionStatus
import com.example.ui.screens.*
import com.example.ui.components.LocalTutorialTargetRegistry
import com.example.ui.components.MandatoryPayoutSetupOverlay
import com.example.ui.components.NewAccountTutorialSteps
import com.example.ui.components.RouteAwareSessionSkeleton
import com.example.ui.components.SpotlightTutorialOverlay
import com.example.ui.components.TransactionReceiptModal
import com.example.ui.components.TutorialTargetRegistry
import com.example.ui.components.WelcomeStarrySkyBackground
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.MyApplicationTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import java.io.File
import android.content.Intent
import androidx.compose.material3.*
import androidx.compose.ui.platform.testTag

class MainActivity : ComponentActivity() {
  private var boundViewModel: InvestmentViewModel? = null

  private fun handleNotificationIntent(intent: Intent?, vm: InvestmentViewModel?) {
    val target = intent?.getStringExtra(com.example.notifications.AlertPayloadHelper.EXTRA_OPEN_TARGET)
    if (com.example.notifications.AlertPayloadHelper.shouldOpenAlertsTarget(target)) {
      vm?.requestOpenAlertsInbox()
      intent?.removeExtra(com.example.notifications.AlertPayloadHelper.EXTRA_OPEN_TARGET)
    }
    val dataUri = intent?.data
    if (dataUri != null) {
      val refCode = com.example.data.ReferralLinkHelper.extractReferralCode(dataUri.toString())
      if (refCode != null) {
        vm?.captureIncomingReferralLink(dataUri.toString(), navigateNow = true)
        intent.data = null
      } else if (
        dataUri.scheme.equals("zilox", ignoreCase = true) &&
        dataUri.host.equals("wallet", ignoreCase = true) &&
        dataUri.path?.startsWith("/deposit") == true
      ) {
        vm?.requestDepositShortcut(0.0)
        vm?.refreshActiveUserBalanceFromCloud()
        intent.data = null
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    var initError: Throwable? = null
    var mainViewModel: InvestmentViewModel? = null
    try {
      mainViewModel = ViewModelProvider(this).get(InvestmentViewModel::class.java)
      boundViewModel = mainViewModel
      handleNotificationIntent(intent, mainViewModel)
    } catch (e: Throwable) {
      initError = e
    }

    setContent {
      MyApplicationTheme {
        if (initError != null) {
          val capturedLog = remember(initError) {
            com.example.diagnostics.AppErrorLogger.recordThrowable(
              context = applicationContext,
              throwable = initError,
              category = com.example.diagnostics.ErrorCategory.STARTUP,
              screenOrSource = "MainActivity.onCreate",
              contextHint = "startup",
              isFatal = true
            )
          }

          LaunchedEffect(capturedLog.errorId) {
            withContext(Dispatchers.IO) {
              runCatching {
                val mgr = com.example.data.FirebaseFirestoreManager(applicationContext)
                if (mgr.saveAppErrorLog(capturedLog).isSuccess) {
                  com.example.diagnostics.AppErrorLogger.markSynced(listOf(capturedLog.errorId))
                }
              }
            }
          }

          StartupRecoveryScreen(
            errorRefCode = capturedLog.errorId,
            onRetry = { this@MainActivity.recreate() }
          )
        } else {
          InvestmentMarketApp(mainViewModel!!)
        }
      }
    }
  }

  override fun onNewIntent(intent: android.content.Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleNotificationIntent(intent, boundViewModel)
  }
}

@Composable
fun InvestmentMarketApp(viewModel: InvestmentViewModel) {
  val navController = rememberNavController()
  val snackbarHostState = remember { SnackbarHostState() }
  val currentBackStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = currentBackStackEntry?.destination?.route ?: "splash"

  // Monitor active session across BOTH currentUsername and currentRoute so protected screens never open logged out
  val currentUsername by viewModel.currentUsername.collectAsState()
  val currentUser by viewModel.currentUser.collectAsState()
  val userTransactions by viewModel.userTransactions.collectAsState()
  val activeReceiptModal by viewModel.activeReceiptModal.collectAsState()
  val pendingOpenAlertsInbox by viewModel.pendingOpenAlertsInbox.collectAsState()
  val pendingDeepLinkReferralCode by viewModel.pendingDeepLinkReferralCode.collectAsState()
  val pendingReferralNavEvent by viewModel.pendingReferralNavEvent.collectAsState()
  var referralSwitchAccountCode by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(pendingReferralNavEvent, currentUsername) {
    val event = pendingReferralNavEvent
    if (event != null) {
      viewModel.consumeReferralNavEvent()
      if (currentUsername == null) {
        val encodedRef = android.net.Uri.encode(event.code)
        navController.navigate("signup?ref=$encodedRef") {
          popUpTo("splash") { inclusive = true }
          launchSingleTop = true
        }
      } else {
        referralSwitchAccountCode = event.code
      }
    }
  }

  // Request POST_NOTIFICATIONS once user is authenticated so it never collides with pre-login Cookie Gate
  val appContext = androidx.compose.ui.platform.LocalContext.current
  val authScope = rememberCoroutineScope()
  LaunchedEffect(Unit) {
    val credMgr = androidx.credentials.CredentialManager.create(appContext)
    com.example.ui.components.attemptAutoSignIn(
      context = appContext,
      credentialManager = credMgr,
      onAuthSuccess = { viewModel.refreshCloudAfterGoogleSignIn() },
      onUnauthenticated = {},
      scope = authScope
    )
  }

  val notificationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
    contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      com.example.notifications.ZeloxFirebaseInitializer.subscribeToGlobalAlertsTopic(appContext)
    }
  }

  LaunchedEffect(currentUsername) {
    if (currentUsername != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
      val granted = androidx.core.content.ContextCompat.checkSelfPermission(
        appContext,
        android.Manifest.permission.POST_NOTIFICATIONS
      ) == android.content.pm.PackageManager.PERMISSION_GRANTED
      if (!granted) {
        kotlinx.coroutines.delay(600)
        notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(pendingOpenAlertsInbox, currentUsername, currentRoute) {
    if (
      pendingOpenAlertsInbox &&
      currentUsername != null &&
      currentRoute !in listOf("splash", "login", "signup?ref={ref}", "auth_lock") &&
      currentRoute != "dashboard"
    ) {
      navController.navigate("dashboard") {
        popUpTo(navController.graph.startDestinationId) { saveState = true }
        launchSingleTop = true
      }
    }
  }

  // Capture all async actions (purchases, resets, validation errors) and render sanitized SnackBar indicators
  LaunchedEffect(Unit) {
    viewModel.actionResult.collect { result ->
      if (result.isSuccess) {
        snackbarHostState.showSnackbar(result.getOrNull() ?: "Success!")
      } else {
        val safeMessage = viewModel.reportCaughtError(
          throwable = result.exceptionOrNull(),
          rawMessage = result.exceptionOrNull()?.message,
          category = com.example.diagnostics.ErrorCategory.UI_ACTION,
          screenOrSource = currentRoute
        )
        snackbarHostState.showSnackbar(safeMessage)
      }
    }
  }

  LaunchedEffect(currentUsername, currentRoute) {
    if (com.example.ui.SessionGuard.shouldRedirectToLogin(currentUsername, currentRoute)) {
      navController.navigate("login") {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
      }
    }
  }

  // Sync any pending Local Deposits 2 transactions whenever the app returns to foreground (e.g. from Custom Tab / browser)
  val appLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
  val cookiesAccepted by viewModel.isCookiesAccepted.collectAsState()
  var backgroundRunStatus by remember {
    mutableStateOf(
      com.example.notifications.BackgroundOptimizationHelper.evaluateBackgroundRunStatus(appContext)
    )
  }
  val appPrefs = remember(appContext) {
    appContext.getSharedPreferences(
      com.example.notifications.AlertPayloadHelper.PREFS_NAME,
      android.content.Context.MODE_PRIVATE
    )
  }
  var alreadyShownInstallBatteryPopup by remember {
    mutableStateOf(com.example.notifications.BackgroundOptimizationHelper.hasShownInstallPrompt(appPrefs))
  }
  var lockPopupForActivationConfirmation by remember { mutableStateOf(false) }

  androidx.compose.runtime.DisposableEffect(appLifecycleOwner, currentUsername) {
    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
      if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        backgroundRunStatus =
          com.example.notifications.BackgroundOptimizationHelper.evaluateBackgroundRunStatus(appContext)
        if (currentUsername != null) {
          viewModel.syncPendingGatewayTransactionsForActiveUser()
          viewModel.refreshActiveUserBalanceFromCloud()
        }
      }
    }
    appLifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      appLifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  val connectionStatus by viewModel.connectionStatus.collectAsState()
  val activeTutorialStepIndex by viewModel.activeTutorialStepIndex.collectAsState()
  val isDashboardTutorialObstructed by viewModel.isDashboardTutorialObstructed.collectAsState()
  val appUpdateInfo by viewModel.appUpdateInfo.collectAsState()
  val outdatedBlock by viewModel.outdatedVersionBlock.collectAsState()
  val maintenanceModeState by viewModel.maintenanceModeState.collectAsState()
  val isCurrentUserAdminEarly = currentUser?.let { viewModel.isUserAdminAuthorized(it.username) } == true
  val isClientAuthRouteEarly = currentRoute !in listOf(
    "splash",
    "login",
    "signup?ref={ref}",
    "auth_lock",
    "admin_panel"
  )
  val isMaintenanceBlockedForUser = maintenanceModeState.enabled &&
    currentUsername != null &&
    isClientAuthRouteEarly &&
    !isCurrentUserAdminEarly
  val tutorialTargetRegistry = remember { TutorialTargetRegistry() }
  val tutorialSteps = NewAccountTutorialSteps.steps
  val festiveThemeState by viewModel.festiveThemeState.collectAsState()

  androidx.compose.runtime.CompositionLocalProvider(
    LocalTutorialTargetRegistry provides tutorialTargetRegistry,
    com.example.ui.festive.LocalFestiveTheme provides festiveThemeState
  ) {
  Box(modifier = Modifier.fillMaxSize()) {
    WelcomeStarrySkyBackground(
      dimAlpha = if (currentRoute == "splash") 0.0f else 0.34f,
      showEdgeScrim = false
    )

    // Subtle ambient falling/rising seasonal particles (non-interactive)
    com.example.ui.festive.FestiveParticleOverlay(
      season = festiveThemeState.season,
      enabled = festiveThemeState.effectsEnabled && currentRoute != "splash"
    )

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = Color.Transparent,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      bottomBar = {
        // Only show bottom bar once a session is active on main authenticated tabs
        val showBottomBar = currentUsername != null &&
          currentRoute in listOf("dashboard", "my_plans", "market", "referrals", "transactions")
        if (showBottomBar) {
          InteractiveBottomBar(
            currentRoute = currentRoute,
            onNavigate = { route ->
              navController.navigate(route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
              }
            }
          )
        }
      }
    ) { innerPadding ->
      NavHost(
        navController = navController,
        startDestination = "splash",
        modifier = Modifier.padding(innerPadding)
      ) {
        // 1. SPLASH ENTRY
        composable("splash") {
          val saved = viewModel.getSavedLogin()
          val context = androidx.compose.ui.platform.LocalContext.current

          LaunchedEffect(currentUsername, currentUser) {
            if (currentUsername != null && currentUser != null) {
              val secVm = if (context is androidx.activity.ComponentActivity) {
                ViewModelProvider(context).get(com.example.ui.SecurityViewModel::class.java)
              } else null
              val method = secVm?.securityMethod?.value ?: "none"
              if (method != "none" && method.isNotEmpty()) {
                navController.navigate("auth_lock") {
                  popUpTo("splash") { inclusive = true }
                }
              } else {
                navController.navigate("dashboard") {
                  popUpTo("splash") { inclusive = true }
                }
              }
            }
          }

          LaunchedEffect(Unit) {
            viewModel.forceSyncAllFromCloud()
            if (
              com.example.ui.SessionGuard.shouldAutoLoginFromSplash(
                currentUsername = currentUsername,
                hasSavedLogin = saved != null,
                cookiesAccepted = viewModel.isCookiesAccepted.value
              )
            ) {
              viewModel.login(saved!!.first, saved.second, rememberMe = true)
            }
          }

          SplashScreen(
            onTimeout = {
              if (currentUsername == null && navController.currentDestination?.route == "splash") {
                val pendingCode = pendingDeepLinkReferralCode
                if (!pendingCode.isNullOrBlank()) {
                  val encoded = android.net.Uri.encode(pendingCode)
                  navController.navigate("signup?ref=$encoded") {
                    popUpTo("splash") { inclusive = true }
                    launchSingleTop = true
                  }
                } else {
                  navController.navigate("login") {
                    popUpTo("splash") { inclusive = true }
                  }
                }
              }
            }
          )

          val authState by viewModel.loginState.collectAsState()
          LaunchedEffect(authState) {
            if (saved != null && authState is AuthState.Error) {
              navController.navigate("login") {
                popUpTo("splash") { inclusive = true }
              }
              viewModel.clearAuthStates()
            }
          }
        }

        // 2. LOG IN
        composable("login") {
          val context = androidx.compose.ui.platform.LocalContext.current
          LoginScreen(
            viewModel = viewModel,
            onNavigateToSignUp = {
              val pendingCode = pendingDeepLinkReferralCode
              if (!pendingCode.isNullOrBlank()) {
                navController.navigate("signup?ref=${android.net.Uri.encode(pendingCode)}")
              } else {
                navController.navigate("signup")
              }
            },
            onLoginSuccess = {
              val secVm = if (context is androidx.activity.ComponentActivity) {
                ViewModelProvider(context).get(com.example.ui.SecurityViewModel::class.java)
              } else null
              val method = secVm?.securityMethod?.value ?: "none"
              if (method != "none" && method.isNotEmpty()) {
                navController.navigate("auth_lock") {
                  popUpTo("login") { inclusive = true }
                }
              } else {
                navController.navigate("dashboard") {
                  popUpTo("login") { inclusive = true }
                }
              }
            },
            onAdminClick = { navController.navigate("admin_panel") }
          )
        }

        composable("auth_lock") {
          if (currentUsername == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            val secVm = androidx.lifecycle.viewmodel.compose.viewModel<com.example.ui.SecurityViewModel>()
            PostLoginAuthLockScreen(
              securityViewModel = secVm,
              onAuthSuccess = {
                navController.navigate("dashboard") {
                  popUpTo("auth_lock") { inclusive = true }
                }
              }
            )
          }
        }

        // 3. SIGN UP
        composable(
          route = "signup?ref={ref}",
          arguments = listOf(
            navArgument("ref") {
              type = NavType.StringType
              nullable = true
              defaultValue = null
            }
          ),
          deepLinks = listOf(
            navDeepLink {
              uriPattern = "https://zelox.com/signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://www.zelox.com/signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://zelox.app/signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://www.zelox.app/signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://v0-zelox-mobile.vercel.app/signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://v0-zelox-mobile.vercel.app/invite?ref={ref}"
            },
            navDeepLink {
              uriPattern = "https://v0-zelox-mobile.vercel.app/invite/{ref}"
            },
            navDeepLink {
              uriPattern = "zelox://signup?ref={ref}"
            },
            navDeepLink {
              uriPattern = "zelox://invite/{ref}"
            },
            navDeepLink {
              uriPattern = "zelox://ref/{ref}"
            }
          )
        ) { backStackEntry ->
          val refCode = com.example.data.ReferralLinkHelper.sanitizeReferralCode(
            backStackEntry.arguments?.getString("ref")
          )
          LaunchedEffect(refCode) {
            if (!refCode.isNullOrBlank()) {
              viewModel.captureIncomingReferralLink(refCode, navigateNow = false)
            }
          }
          SignUpScreen(
            viewModel = viewModel,
            initialReferralCode = refCode,
            onNavigateToLogin = { navController.navigate("login") },
            onSignUpSuccess = {
              navController.navigate("dashboard") {
                popUpTo("signup?ref={ref}") { inclusive = true }
              }
            }
          )
        }

        // 4. MAIN USER PORTFOLIO DASHBOARD / WELCOME SCREEN
        composable("dashboard") {
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            DashboardScreen(
              viewModel = viewModel,
              onNavigateToPlanDetail = { planId ->
                if (planId == "NAVIGATE_ADMIN_PANEL") {
                  navController.navigate("admin_panel")
                } else {
                  navController.navigate("plan_detail/$planId")
                }
              },
              onNavigateToMarket = {
                navController.navigate("market") {
                  popUpTo("dashboard") { saveState = true }
                  launchSingleTop = true
                  restoreState = true
                }
              }
            )
          }
        }

        // My plans screen
        composable("my_plans") {
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            MyPlansScreen(viewModel = viewModel)
          }
        }

        // 5. INVESTMENT PLANS MARKET
        composable("market") {
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            MarketScreen(
              viewModel = viewModel,
              onNavigateToPlanDetail = { planId ->
                navController.navigate("plan_detail/$planId")
              }
            )
          }
        }

        // 5b. DEDICATED REFERRALS TAB
        composable("referrals") {
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            ReferralsScreen(viewModel = viewModel)
          }
        }

        // 6. DETAILED TRANSACTION JOURNAL / AUDIT HISTORY
        composable("transactions") {
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            TransactionsScreen(viewModel = viewModel)
          }
        }

        // 7. PLAN DETAIL / REAL-TIME QUANT BUY AND SELL CALCULATOR
        composable(
          route = "plan_detail/{planId}",
          arguments = listOf(navArgument("planId") { type = NavType.StringType })
        ) { backStackEntry ->
          if (currentUsername == null || currentUser == null) {
            RouteAwareSessionSkeleton(route = currentRoute)
          } else {
            val planId = backStackEntry.arguments?.getString("planId") ?: ""
            PlanDetailScreen(
              planId = planId,
              viewModel = viewModel,
              onBack = { navController.popBackStack() },
              onNavigateToDeposit = { suggestedDollarAmount ->
                viewModel.requestDepositShortcut(suggestedDollarAmount)
                navController.navigate("dashboard") {
                  popUpTo("dashboard") { inclusive = false }
                  launchSingleTop = true
                }
              }
            )
          }
        }

        // 8. SECURE ADMINISTRATIVE PANEL GATED ROUTE
        composable("admin_panel") {
          AdminPanelScreen(
            viewModel = viewModel,
            onBack = { navController.popBackStack() }
          )
        }
      }
    }

    // Roaming seasonal flyby passing randomly across screen every ~25s (non-interactive)
    if (
      currentRoute != "splash" &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null &&
      !isMaintenanceBlockedForUser
    ) {
      com.example.ui.festive.FestiveFlybyOverlay(
        themeState = festiveThemeState
      )
    }

    if (connectionStatus == ConnectionStatus.DISCONNECTED && currentRoute != "admin_panel") {
      OfflineOverlayScreen(
        viewModel = viewModel,
        onAdminClick = { navController.navigate("admin_panel") }
      )
    }

    if (appUpdateInfo != null) {
      ForcedUpdateOverlayScreen(
        update = appUpdateInfo!!,
        context = androidx.compose.ui.platform.LocalContext.current
      )
    }

    if (outdatedBlock != null) {
      com.example.ui.screens.OutdatedAppVersionDialog(
        blockInfo = outdatedBlock!!,
        onDismiss = { viewModel.dismissOutdatedVersionBlock() },
        context = androidx.compose.ui.platform.LocalContext.current
      )
    }

    val showSpotlightTutorial = activeTutorialStepIndex != null &&
      currentRoute == "dashboard" &&
      currentUsername != null &&
      currentUser != null &&
      !isDashboardTutorialObstructed &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null &&
      !isMaintenanceBlockedForUser

    if (showSpotlightTutorial) {
      SpotlightTutorialOverlay(
        stepIndex = activeTutorialStepIndex ?: 0,
        steps = tutorialSteps,
        registry = tutorialTargetRegistry,
        onNextStep = { viewModel.advanceDashboardTutorial(tutorialSteps.size) }
      )
    }

    var isSubmittingPayoutSetup by remember { mutableStateOf(false) }
    var payoutSetupError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(currentUsername) {
      isSubmittingPayoutSetup = false
      payoutSetupError = null
    }

    val isClientAuthenticatedRoute = currentRoute !in listOf(
      "splash",
      "login",
      "signup?ref={ref}",
      "auth_lock",
      "admin_panel"
    )
    val isCurrentUserAdmin = currentUser?.let { viewModel.isUserAdminAuthorized(it.username) } == true
    val fraudBanNotice by viewModel.fraudBanNotice.collectAsState()
    val duplicateFaceReviewNotice by viewModel.duplicateFaceReviewNotice.collectAsState()
    val requestedSecuritySetup by viewModel.requestedSecuritySetup.collectAsState()

    val showMandatoryFaceEnrollment = fraudBanNotice == null &&
      duplicateFaceReviewNotice == null &&
      currentUser != null &&
      currentUsername != null &&
      isClientAuthenticatedRoute &&
      currentUser!!.faceSignature.isBlank() &&
      requestedSecuritySetup == com.example.ui.InvestmentViewModel.SecuritySetupRequest.FACE_KYC &&
      activeTutorialStepIndex == null &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null &&
      !isMaintenanceBlockedForUser

    if (showMandatoryFaceEnrollment) {
      com.example.ui.face.FaceVerificationScreen(
        mode = com.example.ui.face.FaceVerificationMode.ENROLL,
        title = "Register Face Verification",
        subtitle = "One-time security setup to protect your withdrawals, PIN resets, and password recovery. You can finish this now or return to browsing.",
        isMandatoryEnrollment = false,
        onEnrolled = { encodedSignature ->
          viewModel.enrollUserFace(encodedSignature)
          viewModel.clearSecuritySetupRequest()
        },
        onCancel = {
          viewModel.clearSecuritySetupRequest()
        },
        onSignOut = {
          viewModel.clearSecuritySetupRequest()
          viewModel.logout()
        }
      )
    }

    duplicateFaceReviewNotice?.let { notice ->
      com.example.ui.face.DuplicateFaceReviewOverlay(
        notice = notice,
        onContinueToApp = { viewModel.dismissDuplicateFaceReviewNotice() },
        onSignOut = {
          viewModel.dismissDuplicateFaceReviewNotice()
          viewModel.logout()
        }
      )
    }

    fraudBanNotice?.let { notice ->
      com.example.ui.face.DuplicateFaceFraudOverlay(
        notice = notice,
        onBackToLogin = { viewModel.dismissFraudBanNotice() }
      )
    }

    val showMandatoryPayoutSetup = !showMandatoryFaceEnrollment &&
      currentUser != null &&
      currentUsername != null &&
      isClientAuthenticatedRoute &&
      !isCurrentUserAdmin &&
      com.example.data.WithdrawalProfilePolicy.requiresMandatoryPayoutSetup(currentUser) &&
      requestedSecuritySetup == com.example.ui.InvestmentViewModel.SecuritySetupRequest.PAYOUT_SETUP &&
      activeTutorialStepIndex == null &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null &&
      !isMaintenanceBlockedForUser

    if (showMandatoryPayoutSetup) {
      val isCurrentUserNameLocked = remember(currentUser, userTransactions) {
        com.example.data.WithdrawalProfilePolicy.isFullNameLockedByWithdrawal(currentUser, userTransactions)
      }
      MandatoryPayoutSetupOverlay(
        user = currentUser!!,
        isSubmitting = isSubmittingPayoutSetup,
        errorMessage = payoutSetupError,
        isNameLocked = isCurrentUserNameLocked,
        onDismiss = {
          isSubmittingPayoutSetup = false
          payoutSetupError = null
          viewModel.clearSecuritySetupRequest()
        },
        onClearError = { payoutSetupError = null },
        onSignOut = {
          isSubmittingPayoutSetup = false
          payoutSetupError = null
          viewModel.clearSecuritySetupRequest()
          viewModel.logout()
        },
        onSubmit = { fullName, bankName, accountNumber, withdrawalPin, confirmPin ->
          isSubmittingPayoutSetup = true
          payoutSetupError = null
          viewModel.completeMandatoryPayoutSetup(
            fullName = fullName,
            bankName = bankName,
            accountNumber = accountNumber,
            withdrawalPin = withdrawalPin,
            confirmPin = confirmPin
          ) { result ->
            isSubmittingPayoutSetup = false
            if (result.isFailure) {
              payoutSetupError = viewModel.reportCaughtError(
                throwable = result.exceptionOrNull(),
                rawMessage = result.exceptionOrNull()?.message,
                category = com.example.diagnostics.ErrorCategory.UI_ACTION,
                screenOrSource = "MandatoryPayoutSetup"
              )
            } else {
              payoutSetupError = null
              viewModel.clearSecuritySetupRequest()
            }
          }
        }
      )
    }

    if (!showMandatoryPayoutSetup &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null
    ) {
      activeReceiptModal?.let { receipt ->
        TransactionReceiptModal(
          receipt = receipt,
          onDismiss = { viewModel.dismissReceiptModal() }
        )
      }
    }

    if (isMaintenanceBlockedForUser &&
      connectionStatus != ConnectionStatus.DISCONNECTED &&
      appUpdateInfo == null &&
      outdatedBlock == null
    ) {
      com.example.ui.screens.MaintenanceModeLockOverlay(
        state = maintenanceModeState,
        onCheckAgain = { onFinished ->
          viewModel.refreshMaintenanceStatusFromCloud(onDone = onFinished)
        },
        onSignOut = { viewModel.logout() },
        showSignOut = currentUsername != null
      )
    }

    val hasBlockingBackgroundPopupOverlay =
      connectionStatus == ConnectionStatus.DISCONNECTED ||
        appUpdateInfo != null ||
        outdatedBlock != null ||
        isMaintenanceBlockedForUser ||
        showMandatoryPayoutSetup ||
        showSpotlightTutorial ||
        activeReceiptModal != null

    val showGlobalBackgroundRunPopup =
      com.example.notifications.BackgroundOptimizationHelper.shouldShowBackgroundRunPopup(
        currentRoute = currentRoute,
        cookiesAccepted = cookiesAccepted,
        status = backgroundRunStatus,
        isModalLockedForConfirmation = lockPopupForActivationConfirmation,
        alreadyShownOnInstall = alreadyShownInstallBatteryPopup,
        hasBlockingOverlay = hasBlockingBackgroundPopupOverlay
      )

    LaunchedEffect(showGlobalBackgroundRunPopup) {
      if (showGlobalBackgroundRunPopup) {
        com.example.notifications.BackgroundOptimizationHelper.markInstallPromptShown(appPrefs)
      }
    }

    if (showGlobalBackgroundRunPopup) {
      com.example.ui.components.BackgroundRunPopupDialog(
        status = backgroundRunStatus,
        onOpenBatterySettings = {
          lockPopupForActivationConfirmation = true
          com.example.notifications.BackgroundOptimizationHelper.markInstallPromptShown(appPrefs)
          com.example.notifications.BackgroundOptimizationHelper.openAppBatterySettingsDirect(appContext)
        },
        onOpenAllAppsBatteryList = {
          lockPopupForActivationConfirmation = true
          com.example.notifications.BackgroundOptimizationHelper.markInstallPromptShown(appPrefs)
          com.example.notifications.BackgroundOptimizationHelper.openBatteryOptimizationListSettings(appContext)
        },
        onDismiss = {
          lockPopupForActivationConfirmation = false
          alreadyShownInstallBatteryPopup = true
          com.example.notifications.BackgroundOptimizationHelper.markInstallPromptShown(appPrefs)
        }
      )
    }

    referralSwitchAccountCode?.let { inviteCode ->
      AlertDialog(
        onDismissRequest = { referralSwitchAccountCode = null },
        containerColor = com.example.ui.theme.DarkSlateCard,
        shape = RoundedCornerShape(18.dp),
        title = {
          Text(
            text = "Referral Sign-Up Link Ready",
            color = com.example.ui.theme.EmeraldGreen,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
          )
        },
        text = {
          Text(
            text = "This link pre-fills invite code $inviteCode on the Sign Up screen.\n\nYou are currently signed in as @${currentUsername.orEmpty()}. Log out now to test or register a new account with this referral code?",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 13.sp,
            lineHeight = 19.sp
          )
        },
        confirmButton = {
          Button(
            onClick = {
              referralSwitchAccountCode = null
              viewModel.logout()
              viewModel.captureIncomingReferralLink(inviteCode, navigateNow = false)
              navController.navigate("signup?ref=${android.net.Uri.encode(inviteCode)}") {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
              }
            },
            colors = ButtonDefaults.buttonColors(
              containerColor = com.example.ui.theme.EmeraldGreen,
              contentColor = DeepObsidian
            ),
            modifier = Modifier
              .heightIn(min = 48.dp)
              .testTag("referral_switch_logout_btn")
          ) {
            Text(
              text = "OPEN SIGN UP",
              fontWeight = FontWeight.ExtraBold,
              fontSize = 12.sp
            )
          }
        },
        dismissButton = {
          TextButton(
            onClick = { referralSwitchAccountCode = null },
            modifier = Modifier.heightIn(min = 48.dp)
          ) {
            Text("STAY SIGNED IN", color = com.example.ui.theme.SilverGray, fontSize = 12.sp)
          }
        }
      )
    }
  }
  }
}

@Composable
fun ForcedUpdateOverlayScreen(
  update: com.example.data.AppUpdateInfo,
  context: android.content.Context
) {
  val scope = rememberCoroutineScope()
  var isDownloading by remember { mutableStateOf(false) }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(DeepObsidian.copy(alpha = 0.72f))
      .clickable(enabled = false) {},
    contentAlignment = Alignment.Center
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
      Box(
        modifier = Modifier
          .size(80.dp)
          .clip(CircleShape)
          .background(Color(0xFFFFD700).copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          imageVector = androidx.compose.material.icons.Icons.Default.Refresh,
          contentDescription = null,
          tint = Color(0xFFFFD700),
          modifier = Modifier.size(40.dp)
        )
      }

      Text(
        text = "CRITICAL UPDATE REQUIRED",
        color = Color(0xFFFFD700),
        fontSize = 18.sp,
        fontWeight = FontWeight.ExtraBold,
        textAlign = TextAlign.Center
      )

      Text(
        text = "A new version of Zelox is available for download (v${update.version}). To continue enjoying our features safely and seamlessly, you must download and install this update.",
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        textAlign = TextAlign.Center
      )

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(8.dp))
          .background(Color(0xFF16171D))
          .border(1.dp, Color.White.copy(alpha = 0.1f))
          .padding(12.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("NEW VERSION:", color = Color.Gray, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Text("v${update.version}", color = Color(0xFFFFD700), fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
          }
          Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("PACKAGE NAME:", color = Color.Gray, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Text(update.fileName, color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
          }
          Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("PACKAGE SIZE:", color = Color.Gray, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            val sizeInMb = String.format("%.2f MB", update.fileSize.toDouble() / (1024 * 1024))
            Text(sizeInMb, color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
          }
        }
      }

      Button(
        enabled = !isDownloading,
        onClick = {
          isDownloading = true
          try {
            val marketIntent = Intent(
              Intent.ACTION_VIEW,
              android.net.Uri.parse("market://details?id=${context.packageName}")
            ).apply {
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
              context.startActivity(marketIntent)
            } catch (_: android.content.ActivityNotFoundException) {
              val webIntent = Intent(
                Intent.ACTION_VIEW,
                android.net.Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
              ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              }
              context.startActivity(webIntent)
            }
          } catch (e: Exception) {
            val safeMsg = com.example.diagnostics.AppErrorLogger.sanitizeAndLogIfTechnical(
              context = context,
              throwable = e,
              category = com.example.diagnostics.ErrorCategory.UI_ACTION,
              screenOrSource = "AppUpdate.OpenStore"
            )
            android.widget.Toast.makeText(context, safeMsg, android.widget.Toast.LENGTH_LONG).show()
          } finally {
            isDownloading = false
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700)),
        modifier = Modifier
          .fillMaxWidth()
          .height(50.dp),
        shape = RoundedCornerShape(10.dp)
      ) {
        if (isDownloading) {
          CircularProgressIndicator(color = Color(0xFF0D0E11), modifier = Modifier.size(20.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text("OPENING STORE...", color = Color(0xFF0D0E11), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        } else {
          Icon(
            imageVector = androidx.compose.material.icons.Icons.Default.PlayArrow,
            contentDescription = null,
            tint = Color(0xFF0D0E11)
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text("UPDATE ON GOOGLE PLAY", color = Color(0xFF0D0E11), fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
      }
    }
  }
}

@Composable
private fun StartupRecoveryScreen(
  errorRefCode: String,
  onRetry: () -> Unit
) {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(DeepObsidian)
      .padding(24.dp),
    contentAlignment = Alignment.Center
  ) {
    Card(
      modifier = Modifier
        .fillMaxWidth()
        .widthIn(max = 440.dp),
      shape = RoundedCornerShape(18.dp),
      colors = CardDefaults.cardColors(containerColor = Color(0xFF171C26)),
      border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFD700).copy(alpha = 0.35f))
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
      ) {
        Box(
          modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(Color(0xFFFFD700).copy(alpha = 0.14f)),
          contentAlignment = Alignment.Center
        ) {
          Icon(
            imageVector = androidx.compose.material.icons.Icons.Default.Refresh,
            contentDescription = null,
            tint = Color(0xFFFFD700),
            modifier = Modifier.size(32.dp)
          )
        }

        Text(
          text = "Unable to Open Zelox Right Now",
          color = Color.White,
          fontSize = 18.sp,
          fontWeight = FontWeight.ExtraBold,
          textAlign = TextAlign.Center
        )

        Text(
          text = "We hit a temporary issue while loading the app. Your account and balance remain completely safe. Please tap Retry below.",
          color = Color(0xFF8D96A3),
          fontSize = 13.sp,
          lineHeight = 19.sp,
          textAlign = TextAlign.Center
        )

        Box(
          modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DeepObsidian)
            .border(1.dp, Color(0xFF232B39), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
          Text(
            text = "Reference Code: $errorRefCode",
            color = Color(0xFFFFD700),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
          )
        }

        Button(
          onClick = onRetry,
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("startup_error_retry_button"),
          shape = RoundedCornerShape(10.dp),
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676))
        ) {
          Text(
            text = "RETRY STARTUP",
            color = DeepObsidian,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold
          )
        }
      }
    }
  }
}

