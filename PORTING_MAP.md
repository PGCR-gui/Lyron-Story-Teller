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

## Próximas etapas
1. **(feito)** Limpeza de imports e mapa; esqueleto do `desktop/` com janela e notificação do Windows.
2. Camada de plataforma no app Android, sem quebrar nada: `PlatformContext`/armazenamento, arquivos, imagens. Começando pelos arquivos centrais, testando cada passo no build do celular.
3. Trocar os pontos quentes (`ExternalFiles`, `Notifications`, `ImageUtils`, `FontUtils`).
4. Apontar o `desktop/` para os fontes compartilhados e abrir Biblioteca + Leitor no PC.
5. Adaptar para teclado/mouse, editores, configurações, sincronização e, por último, os minigames.
