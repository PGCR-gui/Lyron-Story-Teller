# Mapa de portabilidade: Android → Windows

Gerado por análise do código (60 arquivos Kotlin, ~24 mil linhas), depois de limpar 2.036 imports não usados.

## Resultado

| Grupo | Arquivos | Linhas |
|---|---|---|
| Com uso direto de APIs do Android | 41 | ~18,5 mil |
| Sem Android próprio, mas dependem de arquivo que usa | 17 | ~5,8 mil |
| Portável como está | 2 | 39 |

O acoplamento é **largo, mas raso**: quase todo arquivo toca em `Context`, mas são só ~15 tipos de API. E a interface (Compose) é compartilhável.

## APIs do Android realmente usadas → substituto no Windows

| API (arquivos) | Substituto |
|---|---|
| `Context` (23) e `LocalContext` (26) | `PlatformContext`: pasta de dados (`%APPDATA%\Lyron`), recursos |
| `SharedPreferences` (via Context) | armazenamento chave-valor em arquivo JSON |
| `Uri` (12), `OpenableColumns`, `DocumentsContract` | referência de arquivo por caminho (`java.nio.file.Path`) |
| `rememberLauncherForActivityResult` + `ActivityResultContracts` (9) | seletor de arquivos do Windows (`FileDialog`) |
| `Intent` (8) | abrir link/arquivo com `Desktop`, compartilhar = copiar |
| `Bitmap` (5), `BitmapFactory` (3), `LruCache` (2) | `ImageBitmap` do Skia + `ImageIO` |
| `BackHandler` (3) | tecla Esc / botão voltar da janela |
| `Activity`/`ComponentActivity`/`setContent` (3) | `application { Window { } }` |
| `Lifecycle*`, `lifecycleScope` | `rememberCoroutineScope` / escopo do app |
| `Settings`, `Build`, `PackageManager`, `Manifest` (2–4) | pequenos substitutos ou removidos |
| Firebase (FCM) e `JobScheduler` (Notificações) | **notificação do Windows** (`Tray.sendNotification`) |
| `Updater` (instalar APK) | atualizador próprio do desktop |
| `Typeface`, `Xml`, `Base64` | equivalentes da JVM |

## Pontos quentes (arquivos mais presos ao Android)
`Notifications.kt` (20 APIs), `ExternalFiles.kt` (18), `MainActivity.kt` (13), `FontUtils.kt` (7), `ImageUtils.kt` (6), `Updater.kt` (6), `ReaderDisplay.kt`/`TvMode.kt`/`SettingsScreens.kt`/`StoryEditorScreen.kt`/`TextFileScreens.kt`/`Backup.kt`/`MinigameActivities.kt` (5 cada).
Os arquivos "centrais" que bloqueiam o resto: `Models.kt`, `AppTheme.kt`, `Storage.kt`, `Components.kt`, `SupabaseConfig.kt`.

## Como o build fica (decisão de arquitetura)
- O app Android **não muda de estrutura**: continua um módulo `:app`, compilando offline no Code On The Go.
- O Windows é um **projeto Gradle separado** (`desktop/`), que se compila num PC (precisa baixar o Compose Multiplatform da internet, algo que o Maven offline do celular não tem).
- Os dois compartilharão o mesmo código-fonte, e o que depende do Android passa por uma camada fina de "plataforma" com uma versão para cada sistema.

## Andamento da etapa 2 (camada de plataforma)
- **Feito:** `PlatformApi.kt` (contratos comuns: `KeyValueStore`/`KeyValueEditor`) e `PlatformAndroid.kt` (`PlatformContext`, `keyValueStore`, `appFilesDir`, `appCacheDir`). Os 41 usos de `getSharedPreferences` (9 arquivos) e os 18 de `filesDir`/`cacheDir` já passam por ela.
- **Regra:** `PlatformApi.kt` não importa nada de `android.*`; cada plataforma tem o seu arquivo (`PlatformAndroid.kt`, e no `desktop/` um `PlatformDesktop.kt`).
- **Feito também (fatia de arquivos):** `PlatformUri`, `openInput`/`openOutput` (16 usos de `contentResolver`), `retainReadAccess`, `mimeTypeOf`, `systemAnimationScale` e `displayNameOf` (movido para `PlatformAndroid.kt`). Agora `contentResolver`, `getSharedPreferences`, `filesDir` e `cacheDir` só aparecem na camada de plataforma.
- **Feito também (fatia de imagens):** o app todo usa `ImageBitmap` do Compose; `Bitmap`/`BitmapFactory` só existem em `PlatformAndroid.kt` (`decodeImageBytes`, `decodeImageStream`, `toSquareJpegBytes`, `openAsset`). `android.util.LruCache` foi trocado por `LruMemoryCache` (em `PlatformApi.kt`, JVM puro).
- **Feito também (seletores e Intent):** `rememberOpenFilePicker` / `rememberSaveFilePicker` (12 seletores em 7 arquivos), `openUrl` e `shareText`. Só `ExternalFiles.kt` (permissão de todos os arquivos) e `Notifications.kt` (permissão de notificação) ainda usam `ActivityResultContracts`, e são coisas que não existem no Windows.
- **Feito também (contexto e voltar):** `LocalPlatformContext` (37 usos no lugar de `LocalContext`), `PlatformBackHandler` (3 usos) e a orientação do leitor (`ApplyReaderOrientation`) movida para `PlatformAndroid.kt`.
- **Feito também (tipos):** `Context`→`PlatformContext` (136 usos) e `Uri`→`PlatformUri` (17) nas assinaturas de 21 arquivos; `Uri.parse`/`Uri.fromFile`/`Uri.decode` viraram `parsePlatformUri`/`platformUriFromFile`/`decodeUriComponent`.
- **Feito também (notificações):** `Notifications.kt` ficou comum (quem seguir, o que mudou, `checkForNewContent`, tela de configurações, `NotificationTarget` sem `Intent`) e `NotificationsAndroid.kt` guarda o que é do Android: canais, `postNotification`, `JobService`/agendamento, permissão do Android 13+, e a conversão de/para `Intent`.
  O Windows precisa implementar estas funções (mesmos nomes e assinaturas): `createNotificationChannels`, `notificationsAllowed`, `postNotification`, `scheduleNewContentChecks`, `checkNewContentNow`, `rememberNotificationPermissionRequest`, `requiresNotificationPermission`, `openSystemNotificationSettings`. Plano: `Tray.sendNotification` e uma verificação periódica enquanto o app estiver aberto.
- **Feito também (atualizador e arquivos externos):**
  - `Updater.kt` ficou comum (consulta de releases do GitHub, comparação de versões, download com SHA-256, interface). `UpdaterAndroid.kt` guarda o que é do Android: `installedVersionName`/`installedUpdateTime`, `isInstallerAsset` (`.apk`), `installerFileName` (`update.apk`) e `installUpdate` (instalador do sistema + permissão de fontes desconhecidas). Os nomes passaram a ser genéricos (`downloadReleaseInstaller`, `installUpdate`).
  - **Windows:** `isInstallerAsset` = `.msi`/`.exe`, `installerFileName` = `update.msi`, `installUpdate` = abrir o instalador (`msiexec /i`) e fechar o app. A release do GitHub precisa ter o instalador anexado ao lado do APK.
  - `ExternalFiles.kt` ficou comum (tipos, leitura/gravação de texto, detecção de codificação). `ExternalFilesAndroid.kt` guarda `detectExternalFile` (Intent), a permissão de todos os arquivos (`hasAllFilesAccess`, `rememberHasAllFilesAccess`, `rememberAllFilesAccessRequest`) e `resolveRealPath`. **Windows:** `detectExternalFile` lê o argumento de linha de comando, `hasAllFilesAccess` = verdadeiro, os dois `remember...` não fazem nada, `resolveRealPath` = o próprio caminho.
- **Feito também (os últimos 6 arquivos):** `isTelevisionDevice`, `ApplySystemBars` (barras de status/navegação no tema), `OnAppStopped` (salvar ao ir para segundo plano), `newXmlPullParser` e `verifyFontFileLoads` foram para `PlatformAndroid.kt`; o EPUB usa `java.util.Base64` (igual no Android e no Windows).
  **Windows:** `isTelevisionDevice` = falso, `ApplySystemBars` não faz nada, `OnAppStopped` = ao fechar a janela, `newXmlPullParser` = `XmlPullParserFactory` (kxml2), `verifyFontFileLoads` = carregar a fonte com o Skia/AWT.
- **Feito também (raiz do app):** o `StoryVerseApp` (1.900 linhas: navegação, telas, estado) saiu do `MainActivity.kt` para `StoryVerseApp.kt`, que não importa mais nada do Android (as barras do sistema do leitor passaram por `ApplySystemBars`, e `Uri` virou `PlatformUri`). O `MainActivity.kt` ficou com 55 linhas: só recebe os `Intent`s (link de e-mail, "Abrir com", notificação) e mostra o `StoryVerseApp`.
- **Estado atual:** 8 dos 66 arquivos importam Android, todos esperados: os 4 arquivos de plataforma (`PlatformAndroid`, `NotificationsAndroid`, `ExternalFilesAndroid`, `UpdaterAndroid`), o Firebase gerado pelo build (`FcmBridge`, `PushService`) e a casca (`MainActivity`, `MinigameActivities`).
- **O que o `PlatformUri` do Windows precisa oferecer** (membros usados hoje): `scheme`, `path`, `lastPathSegment`, `host`, `authority`, `toString()`. `PlatformContext` precisa de: `appFilesDir`, `appCacheDir`, `keyValueStore`, `openInput`/`openOutput`, `openAsset`, `retainReadAccess`, `mimeTypeOf`, `systemAnimationScale`, `displayNameOf`, `openUrl`, `shareText`.
- **Feito também (parte 2: o projeto de Windows):** `desktop/` compila o mesmo código-fonte de `app/src/main/java` (sem copiar), excluindo só os 8 arquivos exclusivos do Android, e traz:
  - `PlatformDesktop.kt`: as ~50 funções de plataforma com versão do Windows (armazenamento em JSON em `%APPDATA%\Lyron`, seletores de arquivo do Windows, imagens pelo Skia, notificações pela bandeja, atualizador por `.msi`, Esc como "voltar" etc.). Uma checagem automática confirmou que toda função de plataforma usada pelo código comum tem versão no desktop.
  - `DesktopResources.kt` (um `R` gerado a partir de `res`) e `ComposeShims.kt`/`FontShims.kt` (para `painterResource(R.drawable.x)` e `Font(R.font.x)` continuarem funcionando sem mudar o código comum).
  - `Main.kt`: janela com `MyComposeApplicationTheme { StoryVerseApp() }`.
  - No código comum: `LocalConfiguration` virou `rememberWindowSizeDp()` e `nativeKeyEvent.repeatCount` virou `isKeyRepeat()`.
- **Falta:** compilar no PC e corrigir os erros que aparecerem (esperado: a primeira compilação nunca foi feita). Depois: ícone do app, `detectExternalFile` por linha de comando, ajustes de layout para janela larga e do instalador.

## Próximas etapas
1. **(feito)** Limpeza de imports e mapa; esqueleto do `desktop/` com janela e notificação do Windows.
2. Camada de plataforma no app Android, sem quebrar nada: `PlatformContext`/armazenamento, arquivos, imagens. Começando pelos arquivos centrais, testando cada passo no build do celular.
3. Trocar os pontos quentes (`ExternalFiles`, `Notifications`, `ImageUtils`, `FontUtils`).
4. Apontar o `desktop/` para os fontes compartilhados e abrir Biblioteca + Leitor no PC.
5. Adaptar para teclado/mouse, editores, configurações, sincronização e, por último, os minigames.
