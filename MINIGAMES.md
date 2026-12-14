# Minigames do Lyron como Activities

Cada minigame é uma Activity própria e **exportada**, então outro app (o seu futuro lançador) consegue abri-la.
Todas usam o tema e o modo estante salvos nas configurações do Lyron e tiram as palavras das histórias da biblioteca.

| Jogo | Classe da Activity | Ação (intent) | id |
|---|---|---|---|
| 🔤 Palavra da Estante | `gui.pgcr.storyteller.WordGameActivity` | `gui.pgcr.storyteller.action.PLAY_WORD_GAME` | `word_game` |
| 🧩 Palavras Cruzadas | `gui.pgcr.storyteller.CrosswordActivity` | `gui.pgcr.storyteller.action.PLAY_CROSSWORD` | `crossword` |
| 🔎 Caça-Palavras | `gui.pgcr.storyteller.WordSearchActivity` | `gui.pgcr.storyteller.action.PLAY_WORD_SEARCH` | `word_search` |
| 💀 Jogo da Forca | `gui.pgcr.storyteller.HangmanActivity` | `gui.pgcr.storyteller.action.PLAY_HANGMAN` | `hangman` |

Pacote do app: `gui.pgcr.storyteller`.

## Como abrir de outro app

```kotlin
// 1) Por componente (o mais direto)
startActivity(Intent().setClassName("gui.pgcr.storyteller", "gui.pgcr.storyteller.HangmanActivity"))

// 2) Por ação
startActivity(Intent("gui.pgcr.storyteller.action.PLAY_HANGMAN").setPackage("gui.pgcr.storyteller"))
```

## Como o lançador descobre os minigames sozinho

Todos têm um filtro `ACTION_MAIN` + categoria `gui.pgcr.storyteller.category.MINIGAME`.
Qualquer app que declare a mesma categoria em seus jogos entra na mesma lista, então serve também para os
minigames de **outro app**: basta ele usar a mesma categoria (ou você listar mais categorias no lançador).

No `AndroidManifest.xml` do lançador (Android 11+ exige para enxergar outros apps):

```xml
<queries>
    <intent>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="gui.pgcr.storyteller.category.MINIGAME" />
    </intent>
</queries>
```

No código:

```kotlin
val query = Intent(Intent.ACTION_MAIN).addCategory("gui.pgcr.storyteller.category.MINIGAME")
val games = packageManager.queryIntentActivities(query, PackageManager.GET_META_DATA)
games.forEach { info ->
    val ai = info.activityInfo
    val title = info.loadLabel(packageManager).toString()
    val emoji = ai.metaData?.getString("gui.pgcr.storyteller.minigame.emoji")
    val description = ai.metaData?.getString("gui.pgcr.storyteller.minigame.description")
    val launch = Intent().setClassName(ai.packageName, ai.name)   // abrir: startActivity(launch)
}
```

Metadados de cada Activity: `gui.pgcr.storyteller.minigame.id`, `.emoji`, `.description`.

## Dentro do próprio Lyron

`Minigame.WORD_GAME.intent(context)` (em `MinigameActivities.kt`) devolve a Intent explícita de cada jogo.
A Oficina do app continua abrindo os jogos pelas telas internas; se quiser que ela abra as Activities,
troque cada `onOpen...` por `context.startActivity(Minigame.X.intent(context))`.

---

# Editores: estatísticas e atalhos de teclado

- **Estatísticas detalhadas** (`TextStats.kt`): menu ⋯ do editor de capítulo e do editor de .txt. Cores do gráfico derivadas da cor de destaque do tema.
- **Atalhos de teclado** (`EditorShortcuts.kt`): a tabela `ChapterShortcuts` / `TextFileShortcuts` é a única fonte, usada para detectar as teclas e para montar a tela de ajuda (menu ⋯ > Ajuda: atalhos de teclado, ou **F1** / **Ctrl+/**).

## Editor de capítulo

| Atalho | Ação |
|---|---|
| Ctrl+S | Salvar capítulo |
| Ctrl+Shift+P | Pré-visualizar / voltar à edição |
| Ctrl+F | Buscar no capítulo |
| Ctrl+G ou F3 | Buscar o próximo |
| Ctrl+Shift+G | Estatísticas detalhadas |
| F1 ou Ctrl+/ | Ajuda: atalhos de teclado |
| Ctrl+Z | Desfazer |
| Ctrl+Y ou Ctrl+Shift+Z | Refazer |
| Ctrl+B / Ctrl+I / Ctrl+U | Negrito / Itálico / Sublinhado |
| Ctrl+Shift+X | Tachado |
| Ctrl+\ | Limpar formatação da seleção |
| Ctrl+L / Ctrl+E / Ctrl+R | Alinhar à esquerda / Centralizar / Alinhar à direita |
| Ctrl+Alt+1 / Ctrl+Alt+2 / Ctrl+Alt+0 | Título (H1) / Subtítulo (H2) / Parágrafo normal |
| Ctrl+Shift+Q | Citação |
| Ctrl+Enter | Divisor de cena (* * *) |
| Ctrl+Shift+I | Inserir foto |

## Editor de .txt

| Atalho | Ação |
|---|---|
| Ctrl+S | Salvar |
| Ctrl+Shift+S | Salvar como novo arquivo… |
| Ctrl+Shift+I | Importar em um capítulo… |
| Ctrl+Shift+R | Desfazer alterações (voltar ao último salvo) |
| Ctrl+Shift+G | Estatísticas detalhadas |
| F1 ou Ctrl+/ | Ajuda: atalhos de teclado |

---

# Leitor: tela cheia, orientação e página dupla

- **Tela cheia:** toque curto no meio da tela (entre 25% e 75% da largura; 20%–80% no modo contínuo). Some a barra do app e os botões Anterior/Próximo; ficam só as barras de notificação e de navegação do sistema. Toque no meio de novo (ou o botão voltar) sai da tela cheia. Em tela cheia, virar a página além do fim do capítulo avança de capítulo (ou, se houver escolhas, sai da tela cheia para mostrá-las); no modo contínuo, chegar ao fim da rolagem também sai da tela cheia.
- **Orientação** (menu do leitor e Configurações > Leitor): Retrato (padrão, fixo), Paisagem (fixo), Sensor (gira mesmo com a rotação automática do sistema desligada) ou Seguir o sistema (só gira com a rotação automática ligada). Vale só enquanto o leitor está aberto.
- **Página dupla:** chave no mesmo lugar. Só age em paisagem + modo Paginado. Duas páginas lado a lado com lombada; cada virada avança duas páginas (toque nas bordas ou arraste). A virada é uma folha inteira que gira em torno da lombada por cima da outra página, acompanhando o dedo ao arrastar. Ao girar a tela, entrar/sair da tela cheia ou mudar a fonte, o leitor volta para a página que contém o ponto onde você estava.
- No `AndroidManifest.xml` a `MainActivity` agora tem `configChanges` (orientation, screenSize, keyboard…): sem isso, girar a tela recriava a Activity e o app voltava para a tela inicial.

- **Pré-visualização do tema** (Configurações > Leitor): agora é compacta (no máximo 140 dp de altura) e rola junto com as opções, em vez de ficar fixa no topo. Os temas com foto de fundo faziam o cartão ocupar a tela toda.
- **Abrir livro no meio:** com a animação de capa ligada, ao usar *Continuar* ou abrir um capítulo que não é o primeiro, depois da capa abrir as folhas passam em sequência (de 2 a 14, conforme capítulo/página) até o leitor aparecer na página certa. No começo do livro nada muda.
- **Navegação do leitor:** a página só muda ao **deslizar** ou ao tocar no **cantinho** (faixa de 14% de cada lateral; ajuste em `READER_EDGE_TAP_FRACTION`, em `ReaderDisplay.kt`). Toques mais para o meio entram e saem da tela cheia (em todos os modos: contínuo, paginado e página dupla).
- **Cartões de tema** (lista em Configurações > Leitor): também com altura limitada (até 124 dp), como a pré-visualização.
- **Continuar leitura:** o botão aparece assim que existe progresso salvo (inclusive ao começar a ler, na primeira página). Ao escolher *Ler novamente*, finais já alcançados antes deixam de esconder o botão; ele só some se um final for alcançado na leitura atual (`saveRestartBaseline` / `loadRestartBaseline` em `Storage.kt`).

---

# Modo TV (base)

- **Instalação:** o manifest declara `touchscreen` e `leanback` como não obrigatórios, a categoria `LEANBACK_LAUNCHER` e um banner (`res/drawable/tv_banner.xml`, troque pela arte final). O app passa a aparecer na tela inicial da Android TV.
- **Ativação:** Configurações > Leitor > *Modo TV*: Automático (liga sozinho em Android TV), Ligado ou Desligado. Código em `TvMode.kt`.
- **Destaque de foco:** com o modo TV ligado, todo item clicável ganha contorno grosso na cor de destaque do tema quando recebe o foco do controle remoto/teclado, e realce leve ao passar o mouse ou pressionar (`TvFocusIndication`, aplicado no tema, vale para o app e os minigames).
- **Leitor:** o foco inicial fica na leitura. Setas esquerda/direita (ou PageUp/PageDown/Espaço) viram a página, OK/Enter entra e sai da tela cheia; no modo contínuo, cima/baixo rolam o texto (no fim/início o foco segue para os botões). A roda do mouse vira página no modo paginado. Fora da área de leitura, as setas navegam entre os botões.
- **Ainda não feito:** revisão da ordem de foco tela por tela (Biblioteca, Explorar, Configurações), layout para tela grande (mais colunas, margens), minigames e editores com D-pad.

## Modo TV: correções de foco

- **Biblioteca:** no modo TV o "+" flutuante some (ele prendia o foco entre ele e a barra de navegação) e entra um botão **+ Nova história** no topo da lista, na ordem normal de navegação.
- **Campos de texto** (`AppTextField`, usado em todas as telas, inclusive o editor de história): no modo TV, cima/baixo movem o foco para o campo/botão de cima/de baixo em vez de ficarem presos no cursor (esquerda/direita continuam movendo o cursor). Modificador: `tvFieldNavigation()` em `TvMode.kt`.
- Ainda não tratados: os editores de texto/capítulo (que precisam do cursor para cima/baixo) e os minigames.

---

# Versão para Windows: etapa 1

Veja `PORTING_MAP.md` (mapa do acoplamento com o Android e plano) e `desktop/` (esqueleto do app de Windows, projeto Gradle separado). Nesta etapa também foram removidos 2.036 imports não usados em 31 arquivos (nenhuma mudança de comportamento).

# Continuar leitura: página e rolagem

- **Bug corrigido (modo paginado):** o leitor aplicava a página salva na paginação provisória (antes de medir a tela), com poucas páginas, e regravava o progresso por cima. Agora a página só é aplicada depois da paginação real, e nada é salvo antes disso.
- **Posição por trecho do texto:** além do número da página, salva-se onde a página começa no texto (`bodyOffset`). Ao continuar, o leitor abre na página que contém esse ponto, mesmo que a fonte, a orientação ou a página dupla tenham mudado desde então.
- **Modo contínuo:** salva a posição da rolagem (`scrollFraction`, de 0 a 1, com um pequeno atraso para não gravar a cada pixel) e volta para ela ao continuar.
- Progressos salvos antes desta versão continuam funcionando (usam a página, como antes).

# Leitor: EPUBs com imagens

- **Capítulo só de imagem** (a capa de um EPUB costuma virar o "Capítulo 1"): no modo paginado não aparece mais uma página em branco antes da imagem.
- **Imagens no lugar:** no modo paginado, cada imagem agora fica na posição em que aparece no texto (texto antes, página da imagem, texto depois), em vez de todas irem para o fim do capítulo. O modo contínuo já fazia assim.
