# Lyron para Windows (esqueleto)

Projeto Gradle separado do app Android. O app Android continua intacto e compilando normalmente (inclusive no Code On The Go).

## Pré-requisitos (no PC)
- JDK 17 ou superior
- IntelliJ IDEA (Community serve) ou Gradle instalado
- Para gerar instalador .msi/.exe: WiX Toolset instalado

## Rodar
Abra a pasta `desktop/` no IntelliJ e execute a tarefa `run`, ou, num terminal dentro de `desktop/`:

    gradle run

## Gerar o instalador do Windows

    gradle packageMsi

## Notificações
O push do Firebase fica só no Android. No Windows as notificações usam `Tray`/`TrayState.sendNotification`
(veja `Main.kt`), que aparecem enquanto o app estiver aberto ou na bandeja do sistema.
