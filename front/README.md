# Customizr — site (Angular)

O site do Customizr, com a **mesma aparência do programa de PC**: mesmas cores, os 7 temas, os mesmos ícones e a mesma organização da tela do jogo (barra de navegação | painel | mapa | chat).

Feito em Angular 22 (componentes standalone, signals, sem zone.js). Conversa com o servidor Spring Boot deste repositório pelas mesmas rotas que a tela `/mesa` usa.

## O que já funciona

- **Entrar / criar conta** (`/api/auth/login`, `/user/create`). O token fica na aba (sessionStorage).
- **Suas mesas**: lista das campanhas, quem é o mestre, criar campanha nova.
- **Tela do jogo** (`/mesa/:id`):
  - barra de navegação com as seções do PC (clicar de novo fecha o painel);
  - **Mapa**: cenas da mesa; o mestre abre uma cena pra todos;
  - **Combate**: ordem de iniciativa e turno atual; o mestre rola, passa o turno e encerra;
  - **mapa** de verdade (as mesmas contas da `/mesa`): zoom na roda do mouse, arrastar o vazio move o mapa, clique duplo
    ou "Centralizar" mostra tudo; grade quadrada ou hexagonal; imagens do mapa e dos tokens; PV e condicoes nos tokens;
    **arrastar o seu token** (o mestre arrasta qualquer um), que encaixa na casa e mostra a distancia em pes (verde, amarelo
    na disparada, vermelho alem); **neblina** (jogador nao ve o que esta coberto; o mestre liga/desliga, revela ou cobre
    tudo e pinta casas com "Revelar"/"Cobrir"); **marca da vez** no token de quem esta no turno; **ping** com Alt+clique
    (mestre com Alt+Shift leva a tela de todos); e os **dados rolando pelo mapa** a cada rolagem do chat;
  - **chat** com rolagens (crítico/falha em verde/vermelho), sussurros e os botões de dado;
  - tudo **ao vivo** pelo canal de eventos do servidor (`/live/campaign/{id}/events`): chat, iniciativa, cenas, tokens,
    neblina, ping, paredes e areas.
  - **Regua** (todos): clique ponto a ponto, mostra cada trecho e o total em pes; clique duplo ou Esc termina; a mesa
    toda ve a regua de cada um. **Alfinetes**: clique le a nota (e o verbete do diario, se tiver); o mestre cria com a
    ferramenta Alfinete, arrasta, edita, apaga e escolhe se os jogadores veem.
  - **Paredes, portas e visao**: o mestre traca paredes e portas (arrastando; encaixam nos cantos das casas) e apaga;
    clique na porta abre e fecha (Shift+clique tranca, so o mestre). Com a **visao dinamica** ligada, cada jogador ve so
    o que os tokens dele enxergam (paredes tapam; o que ja viu fica esmaecido). **Iluminacao** Clara, Penumbra ou Escura:
    no escuro so a luz dos tokens (tocha etc.) e a visao no escuro mostram o mapa. Clicando num token, o mestre muda
    visao, visao no escuro, luz, vida, camada, esconde ou tira do mapa.
  - **Areas de magia** (todos): circulo, cone, cubo ou linha, arrastando a partir da origem; quem esta dentro ganha um
    anel (parede no meio protege). O mestre rola as salvaguardas pela area (CD, dano, metade se passar) e marca
    **escuridao magica**.
  - **Criar cena** (com imagem do mapa e grade) e **por token** (personagem, monstro buscado ou so um nome), so o mestre.
  - Ainda so na `/mesa` (e no programa): ataques e alvos pelo token, auras, objetos e marcadores.
- **Tokens deslizam** até a casa nova quando andam (seu ou de outro jogador), em vez de pular.
- **Seletor de tema** em todas as telas (fica salvo no navegador).

- **Fichas**: lista das fichas da mesa (a sua marcada; ficha de outro jogador só o mestre abre) e "Nova ficha". A ficha abre numa janela com a organização do programa de PC:
  - **Principal**: atributos (o valor dá pra editar) com salvaguarda e perícias clicáveis, modo Normal/Vantagem/Desvantagem, Inspiração heroica, PV (dano, cura, temporário, máximo), CA, iniciativa com "Rolar", deslocamento, percepção passiva, dados de vida, teste contra a morte e os ataques com "Atacar";
  - **Traços e magias**: recursos, espaços de magia e talentos;
  - **Personagem**: idiomas, proficiências, sentidos e carga;
  - toda rolagem é feita pelo servidor e vai pro chat da mesa.

Grupo, Diário e Som ainda mostram "vai chegar no site" (existem no programa de PC e na `/mesa`).

## Rodar

Precisa do Node.js 22.22+ ou 24.15+.

```bash
npm install
npm start        # http://localhost:4200
```

O `npm start` usa o `proxy.conf.json`: as chamadas da API vão pro servidor em `http://localhost:8080`. Suba o servidor antes.

> **Cuidado com o banco:** se o `.env` da raiz tiver as credenciais do Railway, o servidor local conecta na **produção**. Pra testar com um banco de mentira, suba assim:
>
> `java -jar target/system-0.0.1-SNAPSHOT.jar "--spring.datasource.url=jdbc:h2:mem:teste;MODE=PostgreSQL;DB_CLOSE_DELAY=-1" --spring.datasource.username=sa --spring.datasource.password=`

Outros comandos: `npm run build` (gera `dist/`), `npm test` (testes).

## Aparência compartilhada com o programa de PC

As cores, os temas e os ícones vêm de `../design/` (ver `design/LEIA-ME.md`). **Não edite** estes arquivos aqui, eles são gerados:

- `src/kit/tokens.css` e `src/kit/customizr.css` (cópias de `design/web/`)
- `src/app/design/temas.ts` e `src/app/design/icones.ts`
- `public/img/` (logo)

Pra mudar uma cor ou o kit: edite em `design/` e rode `java design/GerarTokens.java` na raiz do repositório. O programa de PC e o site mudam juntos.

Componentes novos: use as classes do kit (`panel-card`, `button-primary`, `chip`, `list-view`...) e, quando precisar de cor própria, as variáveis (`var(--c-accent)`, `var(--c-surface)`...), nunca cor fixa — assim os 7 temas funcionam sozinhos.

## Organização

```
src/app/
  core/      auth (login + token + guarda das rotas), api (chamadas), live (eventos ao vivo), theme, models
  shared/    icon (ícones do Customizr), theme-picker
  pages/     login, campaigns (suas mesas), game (tela do jogo)
  design/    (gerado) temas e ícones
src/kit/     (gerado) estilo compartilhado com o programa de PC
```
