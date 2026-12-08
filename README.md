# TELLA

Aplicativo pessoal para organizar séries e filmes, com interface escura, azul e minimalista.

## Etapa 1 — Protótipo funcional

Este primeiro marco entrega a base visual e a navegação do produto em uma versão web responsiva, que pode ser aberta pelo celular.

### Incluído
- Navegação entre Início, Minhas séries, Meus filmes, Quero assistir e Histórico.
- Cadastro manual de séries e filmes.
- Status: acompanhando, quero assistir, assistido e pausado.
- Registro local de temporada e episódio para séries.
- Avanço de episódio e marcação de título como assistido.
- Busca na biblioteca.
- Persistência dos dados no armazenamento local do navegador.

### Como testar
Abra `index.html` em um navegador moderno. Não é necessário instalar dependências nem executar um servidor para testar localmente.

### Observações
- Os dados ficam no armazenamento local do navegador/dispositivo e ainda não sincronizam entre aparelhos.
- A busca de títulos é limitada à biblioteca cadastrada. A integração com catálogo externo será feita em uma etapa posterior.
- Imagens oficiais, datas de estreia, episódios futuros e notificações ainda não estão conectados.
- O ícone atual é provisório e poderá ser substituído pelo logo final.

## Próximas etapas
1. Validar e refinar o protótipo visual e os fluxos principais.
2. Preparar a arquitetura Android nativa com Kotlin e Jetpack Compose.
3. Implementar persistência estruturada e sincronização.
4. Integrar catálogo e dados de séries/filmes.
5. Implementar acompanhamento de lançamentos e notificações.

## Privacidade
O TELLA foi pensado como uma biblioteca pessoal, sem perfis públicos, avaliações sociais, comentários ou recursos de comunidade.