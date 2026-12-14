# Lyron para Windows

Projeto Gradle separado do app Android (que continua compilando sozinho, inclusive no Code On The Go).
Ele compila o **mesmo código-fonte** de `../app/src/main/java`, sem copiar, e troca só o que é do Android:
`src/main/kotlin/PlatformDesktop.kt` faz o papel dos arquivos `...Android.kt`.

## O que instalar no PC
- **JDK 21** (ou 17 a 23). Confira com `java -version`.
- **Gradle** (zip de ~130 MB, bem mais leve que o IntelliJ): https://gradle.org/releases/ (pegue a versão mais recente), descompacte e coloque a pasta `bin` no PATH. Confira com `gradle -v`.
- Qualquer editor de texto para ler os erros. O IntelliJ só é necessário se você quiser editar o código com sugestões.
- Para gerar o instalador `.msi`/`.exe`: **WiX Toolset** (opcional; só para empacotar).

A primeira compilação baixa as bibliotecas (Compose, Skia, Supabase, Ktor): alguns centenas de MB, uma vez só.

## Rodar

    cd desktop
    gradle run

## Gerar o instalador

    gradle packageMsi

O instalador sai em `build/compose/binaries/main/msi/`.

## Se algo não compilar
Copie as linhas que começam com `e:` (erros) e mande de volta. É esperado que a primeira compilação aponte
alguns erros, porque este código nunca foi compilado no desktop.

## Onde ficam os dados
`%APPDATA%\Lyron\files` (histórias, fontes, configurações em `prefs\*.json`) e `%LOCALAPPDATA%\Lyron\cache`.

## Atualizador
No Windows o app procura um arquivo **`.msi`** anexado à release do GitHub (o APK é só do Android).
