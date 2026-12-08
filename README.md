# TELLA

Aplicativo pessoal de séries e filmes. Identidade visual escura, azul e minimalista.

## Etapa 1 — Protótipo HTML

Os arquivos originais index.html, styles.css, app.js e assets/ permanecem no repositório como referência do protótipo visual e funcional.

## Etapa 2 — Aplicativo Android nativo

O projeto Android utiliza Kotlin e Jetpack Compose.

### Abrir e executar
1. Abra o repositório no Android Studio.
2. Aguarde a sincronização do Gradle.
3. Execute a configuração app em um dispositivo ou emulador Android.

### Estrutura
- app/src/main/java/com/juliaemanuelep/tella/MainActivity.kt — interface Compose e navegação inicial.
- app/src/main/AndroidManifest.xml — configuração do aplicativo.
- app/build.gradle.kts — dependências e configuração Android.

### Notificações
- Verificação automática em segundo plano a cada 24 horas, com conexão à internet.
- Séries vinculadas ao TVmaze: episódios lançados recentemente e episódios previstos para os próximos sete dias.
- Filmes vinculados ao TMDB: estreias previstas para os próximos sete dias e lançamentos recentes.
- Controle para ativar ou desativar os avisos em Configurações.
- Avisos deduplicados para não repetir o mesmo episódio ou estreia.
- O Android exige permissão de notificações; nenhum aviso é exibido se a permissão estiver negada.

A verificação usa os IDs de catálogo salvos na biblioteca. Títulos cadastrados manualmente sem vínculo com TVmaze/TMDB não podem ser consultados automaticamente.

## Privacidade
O TELLA é uma biblioteca pessoal, sem perfis públicos, avaliações sociais, comentários ou recursos de comunidade.


## Atualizações do aplicativo

As versões publicadas na aba Releases incluem o APK assinado. Em Configurações > Atualizações, o TELLA consulta a versão mais recente, baixa o APK e abre o instalador oficial do Android. O Android solicita confirmação da instalação; os dados locais da biblioteca são preservados quando a atualização usa a mesma assinatura.
