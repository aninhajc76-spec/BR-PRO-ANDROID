"""BR PRO Android 1.5.0 - paridade Samsung final, desempenho e seguranca.

Testes estaticos locais (sem rede, sem producao, sem credencial).
Cada gate nomeia o comportamento que protege; nao prova reproducao no
aparelho - isso so o APK no aparelho/emulador do Bruno confirma.
"""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
k = root / 'player/src/main/java/com/viraplay/player'
shared = root / 'shared/src/main/java/com/viraplay/shared'
read = lambda name: (k / name).read_text()
app, tv, mobile, player = read('BrProApp.kt'), read('TvScreens.kt'), read('MobileScreens.kt'), read('PlayerScreen.kt')
panel, preview, logic = read('BrProPanel.kt'), read('LivePreview.kt'), read('ParityLogic.kt')
prefs, common = read('PlaybackPreferences.kt'), read('CommonComponents.kt')
build = (root / 'player/build.gradle.kts').read_text()
gradle_props = (root / 'gradle.properties').read_text()
main_activity = read('MainActivity.kt')
picker = read('LiveChannelPicker.kt')
theme = read('Theme.kt')
splash = read('StartupSplash.kt')
series = read('SeriesDetailScreen.kt')
styles = (root / 'player/src/main/res/values/styles.xml').read_text()
res = root / 'player/src/main/res'
manifest = (root / 'player/src/main/AndroidManifest.xml').read_text()
all_kt = '\n'.join(p.read_text() for p in list(k.glob('*.kt')) + list(shared.glob('*.kt')))

gates = {
    # identidade / versao / assinatura preservadas
    'applicationId e endpoints preservados': 'applicationId = "com.brpro.android"' in build
        and 'const val BASE = "https://brpro.pkdigital.shop"' in panel
        and '/api/login.php' in panel and '/api/catalog.php' in panel,
    'versao 1.5.1 vc21 piso anti-workflow antigo': 'maxOf(providers.gradleProperty("brproVersionCode")' in build and '?: 21, 21)' in build and 'takeIf { it != "1.5.0" } ?: "1.5.1"' in build,
    'assinatura so por secrets do GitHub': all(x in build for x in
        ('BRPRO_KEYSTORE_PATH', 'BRPRO_STORE_PASSWORD', 'BRPRO_KEY_ALIAS', 'BRPRO_KEY_PASSWORD')),
    # login salvo manual + demo
    'login automatico salvo uma vez + Trocar conta (Roku/Bruno)':
        'signIn(saved.first, saved.second)' in app
        and app.count('signIn(saved.first') == 1
        and 'isDemoCredential(saved.first, saved.second)' in app
        and 'loginStore.clear()' in app and 'Trocar conta' in app
        and 'hasSavedAccount' in app,
    'usuario visivel, senha oculta': 'PasswordVisualTransformation()' in app,
    'tela Entrando no catalogo': 'Entrando no catálogo...' in app and 'BrProBusy' in app,
    'demo nunca salvo': 'isDemoCredential' in app and 'loginStore.clear()' in app
        and 'BRPRO_LOCAL_DEMO' in app,
    # previa com som + promocao sem recarregar (prioridade)
    'previa com som por padrao': 'muted: Boolean = false' in preview and 'volume = if (muted) 0f else 1f' in preview,
    'promocao da previa sem recarregar': 'LivePreviewSession.promote' in app
        and 'promotedPlayer' in player and 'isTransferred' in preview,
    'previa demo local sem painel': 'BRPRO_LOCAL_DEMO' in preview and 'nature_demo' in preview,
    # hero / vencimento / idioma / design limpo
    'hero capas trocando 6s': 'delay(6_000)' in tv and 'heroPool' in tv and 'delay(6_000)' in mobile,
    'vencimento so faltando 3 dias ou menos (regra Bruno)': 'accessNotice' in tv
        and 'expiryInfo(' in app and 'if (days > 3L) return null' in logic
        and 'Vencimento não informado pelo painel' not in logic,
    'aviso amarelo ate 3 dias e vermelho vencido': 'days in 2L..3L' in logic
        and '0xFFFFC107' in tv and 'expiry.expired' in tv and 'expiry.expired' in mobile
        and 'expired = days < 0L' in logic,
    'BR/EN login + idioma do aparelho, sem BR/EN na home TV': 'LanguageToggle(' in app
        and 'LanguageToggle' not in tv and 'resolveAppLanguage' in logic,
    'logo limpa sem quadrado/TV': 'brpro_logo_clean' in app and 'viraplay_wordmark' not in all_kt,
    # .b64 dentro de res/ quebra o mergeDebugResources (AAPT exige .xml/.png);
    # as fontes base64 ficam em player/assets-src e o workflow decodifica.
    'sem .b64 dentro de res': not list((root / 'player/src/main/res').rglob('*.b64'))
        and (root / 'player/assets-src/brpro_logo_clean.png.b64').is_file()
        and (root / 'player/assets-src/brpro_mascote.png.b64').is_file(),
    'fundo limpo sem foto pesada': 'brpro_bg_wallpaper' not in all_kt,
    'textos sem duplicacao home': 'TV EXPERIENCE' not in tv and 'PREMIUM PLAYER' not in common
        and tv.count('canais •') == 0,
    # EPG / lista no player / seek / OK / contador / proximo / continuar
    'EPG lista embaixo da previa com agora': 'epgNowIndex' in tv and 'epgNowIndex' in mobile,
    'lista de canais sem sair do player': 'LiveChannelPicker(' in player and 'pendingChannel = it' in player,
    'seek segurando seta/REW/FF para ao soltar': 'Key.MediaRewind' in player and 'Key.MediaFastForward' in player
        and 'scrubTargetMs' in player and 'KeyEventType.KeyUp' in player,
    'seek nao anda sozinho sem keyup': 'delay(950)' in player,
    'OK nao pausa sozinho (foco Pausar + fantasma)': 'openedAtMs > 700L' in player
        and player.count('focusRequester(controlsFocus)') == 2,
    'contador real com relogio auto-recuperavel': 'PlaybackClock' in logic and 'displayPosition' in player,
    'proximo episodio ~60s + auto ao terminar': 'shouldShowNextEpisodeCard' in player
        and 'STATE_ENDED' in player and '60_000L' in logic,
    'continuar com pergunta temporada/episodio/posicao': 'Continuar assistindo?' in app
        and 'T${item.season' in app,
    'carregando so bufferizando': 'SHOW_BUFFERING_NEVER' in player and 'buffering && error == null' in player,
    # formatos / manutencao / paginacao
    'formatos em Configuracoes > Reproducao': all(x in app for x in
        ('LiveFormat.AUTO', 'LiveFormat.TS', 'LiveFormat.MPEG', 'LiveFormat.M3U8'))
        and 'live_format_v1' in prefs,
    'formato manda na previa e tela cheia': 'prefs.liveFormat' in preview and 'prefs.liveFormat' in app
        and 'liveExtension(liveFormat' in panel,
    'manutencao health/login/catalogo 503': 'maintenanceState()' in panel
        and 'BrProMaintenanceException' in panel and 'BrProMaintenance(' in app
        and 'delay(30_000)' in app,
    'catalogo paginado page/per_page': '"page" to page.toString()' in panel
        and '"per_page" to "1000"' in panel and 'has_next' in panel,
    'episodios nunca paginados': 'get_series_info' in panel and 'catalogPaged(session, streamsAction)' in panel,
    # desempenho de abertura
    'home abre com catalogo guardado e atualiza atras': 'hasCatalog' in app
        and 'scope.launch { refreshCatalog() }' in app,
    'splash visivel tempo minimo real sem depender de escala de animacao':
        'withFrameMillis' in splash and '/ 1600f' in splash and 'Animatable' not in splash
        and 'fillMaxWidth(barProgress' in splash,
    # seguranca local (kit OWASP/BugHunter, sem atacar producao)
    'sem segredo/keystore no pacote': not list(root.rglob('*.jks')) and not list(root.rglob('*.keystore'))
        and not list(root.rglob('*.pem')) and not list(root.rglob('*.key')),
    'sem log de credencial/token': not re.search(r'Log\.[a-z]+\([^)]*(password|token|senha)', all_kt, re.I)
        and 'println(' not in all_kt,
    'token nao gravado em texto puro': 'putMeta("brpro_token"' not in app,
    'login salvo cifrado AndroidKeyStore': 'AndroidKeyStore' in panel and 'AES/GCM/NoPadding' in panel,
    'backup desligado': 'android:allowBackup="false"' in manifest,
    'exported so launcher, sem deep link': manifest.count('android:exported="true"') == 1
        and 'android.intent.action.VIEW' not in manifest and 'BROWSABLE' not in manifest,
    'permissao minima (so INTERNET)': manifest.count('uses-permission') == 1
        and 'android.permission.INTERNET' in manifest,
    'painel somente HTTPS no codigo': 'http://brpro' not in all_kt and 'https://brpro.pkdigital.shop' in panel,
    'sem codigo morto de ativacao/DNS': not (k / 'SupportSettingsScreens.kt').exists(),
    # rodada de reforco pos-teste no celular (18/12/2026)
    'icone adaptativo v26 + fallback API<26 sem PNG novo':
        (res / 'mipmap-anydpi-v26/ic_launcher.xml').is_file()
        and (res / 'mipmap-anydpi-v26/ic_launcher_round.xml').is_file()
        and (res / 'mipmap-anydpi/ic_launcher.xml').is_file()
        and (res / 'mipmap-anydpi/ic_launcher_round.xml').is_file()
        and 'adaptive-icon' in (res / 'mipmap-anydpi-v26/ic_launcher.xml').read_text()
        and 'android:inset="-6%"' in (res / 'drawable-anydpi-v26/ic_launcher_foreground.xml').read_text()
        and 'android:icon="@mipmap/ic_launcher"' in manifest
        and 'android:roundIcon="@mipmap/ic_launcher_round"' in manifest
        and 'android:banner="@drawable/brpro_tv_banner"' in manifest,
    'setas de categoria visiveis com foco':
        picker.count('color = Color.White, fontSize = 28.sp') == 2
        and 'prevArrowFocused' in picker and 'nextArrowFocused' in picker,
    'PiP so tela cheia tocando sem TV, controles escondidos':
        'android:supportsPictureInPicture="true"' in manifest
        and 'val pictureInPictureEligible = !isTv && isPlaying && !buffering' in player
        and 'setAutoEnterEnabled' in main_activity
        and 'onUserLeaveHint' in main_activity
        and 'controlsVisible && !channelPickerOpen && !inPictureInPicture' in player
        and 'SCREEN_ORIENTATION_UNSPECIFIED' in main_activity,
    'tela grande redimensionavel sem forcar orientacao':
        'android:resizeableActivity="true"' in manifest
        and 'smallestScreenWidthDp >= 600' in player
        and 'if (!isTv && !largeScreen)' in player,
    'jniLibs nao comprimidas + extractNativeLibs desligado':
        'useLegacyPackaging = false' in build
        and 'android:extractNativeLibs="false"' in manifest,
    'fragment antigo elevado por constraint se entrar transitiva':
        'constraints {' in build
        and 'dependencyConstraints' not in build
        and 'androidx.fragment:fragment:1.8.9' in build,
    'R8 reducao otimizada de recursos':
        'android.r8.optimizedResourceShrinking=true' in gradle_props
        and 'isMinifyEnabled = true' in build and 'isShrinkResources = true' in build,
    'progresso gravado a cada 5s no loop, nao a cada 500ms':
        '++progressTicks >= 10' in player,
    # rodada design TV = Samsung final (18/12/2026, teste na TV do usuario)
    'tema escuro completo sem dialogo claro': all(x in theme for x in (
        'surfaceContainerHigh = Color(0xFF0D1B2E)', 'onSurface = Color.White',
        'surfaceTint = Color(0xFF071321)', 'background = VpBg'))
        and app.count('containerColor = Color(0xFF07111E)') == 4,
    'sem flash branco na abertura': '#020711' in styles
        and 'Color.rgb(2, 7, 17)' in main_activity
        and '.alpha(exitAlpha)' in splash
        and 'Modifier\n            .fillMaxSize()\n            .alpha(exitAlpha.value)' not in splash,
    'menu/categoria TV vermelhos Samsung, sem azul saturado': '0xFFEF152B' in tv
        and '0xFF6E0E1B' in tv and '0xFF3C25A8' not in tv and '0xFF33248B' not in tv
        and '0xFF071A35' not in tv,
    'foco TV anel branco raio 12': 'if (focused) Color.White else VpBorderSoft' in common
        and 'shape = RoundedCornerShape(12.dp)' in common,
    'vencimento TV legivel inteiro': 'fontSize = 12.sp,\n                            lineHeight = 16.sp' in tv,
    'PIN traduzido nas configuracoes': 'The PIN is asked when opening a protected category' in app
        and 'Text("O PIN' not in app,
    'previa TV placeholder limpo com instrucao OK': 'OK: start preview with sound' in tv
        and 'alpha = .38f' in tv,
    'carregamento Samsung anel azul/vermelho horario + barra duas cores': all(x in common for x in (
        'BrProLoadingRing', 'Color(0xFF29A9FF)', 'Color(0xFFFF2A2F)',
        'rotationZ = rotation', 'BrProLoadingBar', 'Color(0xFF159CFF)'))
        and common.count('withFrameMillis') >= 2
        and 'rememberInfiniteTransition' not in common
        and 'BrProLoadingRing(size = 72.dp)' in app
        and 'BrProLoadingRing(size = 54.dp)' in splash
        and 'Autenticando sua conta...' in app,
    'carregamento novo em episodios/player/previa/grade (sem spinner antigo)':
        'CircularProgressIndicator' not in all_kt
        and 'BrProLoadingRing' in read('SeriesDetailScreen.kt')
        and 'BrProLoadingBar' in read('SeriesDetailScreen.kt'),
    'serie mesma tela capa+temporadas+episodios, OK direto':
        'EpisodesPane(' in read('SeriesDetailScreen.kt')
        and 'onPlay(episode)' in read('SeriesDetailScreen.kt'),
    'home TV hero menor + fileiras Samsung/Roku sem caixas de contagem':
        'height(168.dp)' in tv and 'TvHomeRow(' in tv
        and 'Filmes em alta' in tv and 'Séries em destaque' in tv
        and 'TV ao Vivo' in tv and 'Ver todos' in tv
        and 'PremiumActionCard' not in tv and 'TvHomeCounts' not in tv
        and 'movieRow = movies.take(12)' in tv and 'liveRow' in tv,
    'home celular fileiras filmes/series/ao vivo':
        'Filmes em alta' in mobile and 'TV ao Vivo' in mobile
        and 'db.query(ContentType.LIVE, limit = 60)' in mobile,
    'serie TV banner topo + temporadas + grade 2 colunas Samsung/Roku':
        'SeriesBanner(' in read('SeriesDetailScreen.kt')
        and 'GridCells.Fixed(2)' in read('SeriesDetailScreen.kt')
        and 'TEMPORADAS' in read('SeriesDetailScreen.kt')
        and 'Voltar às séries' in read('SeriesDetailScreen.kt')
        and 'SeriesInfoPane' not in read('SeriesDetailScreen.kt'),
    'menu TV compacto em 540dp sem cortar vencimento':
        'compactRail' in tv and 'screenHeightDp <= 600' in tv,
    'menu celular fundo limpo indicador vermelho': 'NavigationBar(containerColor = Color(0xFF02040A)' in mobile
        and 'indicatorColor = VpCyan.copy(alpha = 0.28f)' in mobile
        and '0xFF071B35' not in mobile,
    'menu canais 25% celular e TV': '.fillMaxWidth(.25f)' in player
        and '.43f' not in player and '.27f' not in player,
    'login TV compacto Entrar inteiro + safe area': 'compactLogin' in app
        and 'screenHeightDp <= 620' in app and 'height(if (compactLogin) 78.dp' in app
        and 'padding(horizontal = 28.dp, vertical = 20.dp)' in app,
    'deteccao TV caixa generica com D-pad': 'screenWidthDp >= 840' in read('BrProLayoutMode.kt')
        and 'smallestScreenWidthDp >= 540' in read('BrProLayoutMode.kt'),
    'overscan TV margens seguras': 'padding(horizontal = 24.dp' in tv
        and 'padding(horizontal = 28.dp, vertical = 18.dp)' in tv,
    'controles player compactos TV e celular': 'height(32.dp).widthIn(min = 62.dp, max = 126.dp)' in player
        and 'Modifier.height(38.dp)' in player and 'height(28.dp)' in player
        and '"Lista de canais"' not in player and '"Canal anterior"' not in player,
    'proximo episodio cartao 60s + manual + auto sem cascata':
        'shouldShowNextEpisodeCard' in player and 'remaining in 1L..60_000L' in logic
        and 'Player.STATE_ENDED' in player and 'compatWasPlaying' in player
        and 'canFocus = !isTv' in player and player.count('nextAutoFired = true') >= 3,
    'menu lateral TV agrupado sem buraco antes de Configuracoes':
        'Configuracoes agrupada com o menu' in tv
        and tv.index('Icons.Filled.History') < tv.index('Icons.Filled.Settings')
        and 'Spacer(Modifier.weight(1f))\n\n            TvSideRailButton(compactRail, tr("Configurações"' not in tv,
    'foco TV inicial e retido na categoria (nao foge pra aba de cima)':
        tv.count('selectedCategoryFocus.requestFocus()') == 2
        and tv.count('Modifier.focusRequester(selectedCategoryFocus)') >= 6
        and 'favoriteFocusable = false' in tv,
    'selecionado discreto, foco real anel branco':
        '0xFF6E0E1B' in tv and '0xFFA81124' not in tv,
    'hero Assistir focavel inteiro, caixa nao e foco':
        'homeContentFocus' in tv and 'height(168.dp)' in tv
        and tv.count('Assistir agora') >= 1,
    'serie TV compacta banner menor sinopse 2 linhas':
        'width(52.dp).height(76.dp)' in series and 'maxLines = 2' in series
        and 'width(96.dp).height(140.dp)' not in series,
    'temporada foco retido mesmo tipo de botao':
        'seasonFocus.requestFocus()' in series
        and 'Modifier.focusRequester(seasonFocus)' in series
        and 'OutlinedButton(colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF496079)), shape = RoundedCornerShape(9.dp), onClick = { onSeason(season) })' not in series,
    'login nunca cai por salvar credencial (fallback Keystore projetor)':
        'fun save(username: String, password: String): Boolean' in panel
        and '"ks1:" + encWith(keyStoreKey(), plain)' in panel
        and '"sw1:" + encWith(softwareKey(), plain)' in panel
        and 'brpro_login_fallback_v1' in panel and 'keystore_broken' in panel and 'SecureRandom' in panel
        and 'SecretKeySpec(raw, "AES")' in panel
        and 'runCatching { loginStore.save(username, password) }' in app
        and 'hasSavedAccount = withContext(Dispatchers.IO)' in app,
    'salvo antigo ilegivel limpa e pede manual uma vez':
        'prefs.edit().remove("login").apply()' in panel
        and 'raw.startsWith("sw1:")' in panel and 'raw.startsWith("ks1:")' in panel,
    'erro tecnico ingles nunca na tela de login':
        'operation failed' in app and 'Não foi possível entrar. Confira usuário e senha' in app
        and 'error = (e.message' not in app,
    'PIN adulto: APK direto libera com PIN, AAB Play bloqueia':
        'playBundle.toString()' in build and 'contains("bundle"' in build
        and 'adultCategoriesVisible' in app and 'prefs.hasPin()' in app
        and 'if (adultUnlocked || !prefs.parentalEnabled) { action(); return }' in app
        and 'showAdultCategories' in tv and 'showAdultCategories' in mobile,
    'identificador plataforma aditivo no login':
        '.put("platform", "android")' in panel
        and '.put("app_version", BuildConfig.VERSION_NAME)' in panel
        and panel.count('/api/login.php') >= 1,
    'previa buffer maior + URL em cache + espera curta':
        'DefaultLoadControl' in preview and 'setBufferDurationsMs(15_000, 50_000' in preview
        and 'cachedUrl' in preview and 'delay(120)' in preview and 'delay(350)' not in preview,
    'serie episodios com imagenzinha e banner menor':
        'item.image ?: item.backdrop ?: parentImage' in series
        and 'width(64.dp).height(38.dp)' in series
        and 'width(84.dp)' in series and 'maxLines = 3' in series,
    'menu canais sem faixa Controles/Fechar':
        '"Controles"' not in picker and '"Fechar"' not in picker
        and 'onControls' in picker and 'onClose' in picker,
    'celular deitado adaptativo AUTO, seletor manda':
        'phoneLandscape' in app and 'detectedTv || phoneLandscape' in app
        and 'BrProLayoutMode.MOBILE -> false' in app
        and 'smallestScreenWidthDp < 600' in app,
    'refino HD fundo/capa sem mudar design':
        'Brush.verticalGradient' in common and 'ImageRequest.Builder' in common
        and 'crossfade(true)' in common,
    'atualizar reautentica e troca vencimento (renovacao some aviso)':
        'suspend fun revalidateSession(retryOnce: Boolean = false): Boolean' in app
        and 'BrProPanel.signIn(credentials.first, credentials.second)' in app
        and 'sessionExpiryEpoch = BrProPanel.info(fresh).expiresAtEpochSeconds' in app
        and 'revalidateSession(retryOnce = manual)' in app
        and 'remember(sessionExpiryEpoch, demoMode, AppLanguage.code)' in app,
    'revalidacao nao repete login e tenta de novo no manual':
        'lastSessionCheckMs < 90_000L' in app
        and 'val attempts = if (retryOnce) 2 else 1' in app
        and 'kotlinx.coroutines.delay(4_000)' in app,
    'resultado atualizar mostra vencimento confirmado pelo painel':
        'expiryDateText(sessionExpiryEpoch)' in app
        and 'Lista vence em $confirmed' in app
        and 'fun expiryDateText(' in logic,
    'configuracoes mostra vencimento confirmado':
        'expiryText = expiryDateText(' in app
        and 'Lista vence em $date' in app,
    'offline mantem ultimo vencimento conhecido':
        'Sem rede/painel fora: fica o ultimo vencimento conhecido' in app
        and 'Mantive o catálogo e o vencimento conhecidos' in app,
    'voltar ao app revalida vencimento sem travar':
        'DefaultLifecycleObserver' in app and 'override fun onResume' in app
        and 'lastSessionCheckMs > 15_000L' in app
        and 'runCatching { revalidateSession() }' in app,
    'atualizar manual mostra anel barra texto e resultado':
        'CatalogRefreshCard(' in app and 'Atualizando catálogo...' in app
        and 'BrProLoadingRing(size = 34.dp)' in app
        and 'Catálogo atualizado.' in app
        and 'Não foi possível atualizar. Confira a conexão' in app
        and 'refreshCatalog(true, manual = true)' in app,
    'botoes atualizar desabilitados durante (home/config/TV)':
        'enabled = !refreshing' in mobile and 'BrProLoadingRing(size = 24.dp)' in mobile
        and app.count('enabled = !refreshing') >= 1
        and 'BrProLoadingRing(size = 22.dp)' in app
        and 'Atualizando...' in tv and 'if (refreshing) ({}) else onRefresh' in tv,
    'XML valido': all(ET.parse(f).getroot() is not None for f in root.rglob('*.xml')
                      if 'build' not in f.parts),
}

failed = []
for name, ok in gates.items():
    print(('PASS' if ok else 'FAIL') + ' ' + name)
    if not ok:
        failed.append(name)
print(f'{len(gates) - len(failed)}/{len(gates)} gates')
assert not failed, failed
