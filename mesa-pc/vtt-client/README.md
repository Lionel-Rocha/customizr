# Customizr

*historias em volta da fogueira*

Esta e a **mesa de jogo do Customizr** (https://github.com/Lionel-Rocha/customizr): o servidor
de la cuida da campanha e do mundo; este programa e onde a sessao acontece. Ver
`../INTEGRACAO-CUSTOMIZR.md` pro plano de ligar os dois.

Customizr (antes "Embertale" e "VTT Caseiro") e uma mesa virtual de RPG (virtual tabletop) caseira, organizado em volta do conceito de
**Mesa** (campanha) -- igual Roll20 ("Game") ou Foundry ("World"): voce
escolhe ou cria uma mesa ao abrir o programa, e dali em diante cenas
(mapas) e fichas de personagem vivem dentro dela, listadas, sem
dialogo de "abrir arquivo" espalhado pelo meio do jogo.

## Como rodar

### Jeito mais facil: o launcher (Customizr.exe)

Dois cliques em **`Criar launcher do Customizr.cmd`** (na pasta `vtt-caseiro-classes`).
Ele compila e gera a pasta **`Customizr`** com o **`Customizr.exe`** (icone da
fogueira, sem janela preta, com o Java embutido: nao precisa de JDK nem Maven pra
abrir) e um atalho **`Customizr`** na mesma pasta. No fim ele pergunta se quer um
atalho na area de trabalho tambem.

- Depois disso, e so abrir pelo atalho. A pasta `Customizr` (~140 MB) pode ser
  copiada pra outro computador Windows ou pra um pendrive.
- Mudou o codigo? Rode o `Criar launcher` de novo (o .exe e uma "foto" do programa).
- Suas mesas e preferencias NAO ficam dentro da pasta `Customizr`; apagar e recriar
  o launcher nao perde nada.
- Criar o launcher precisa de um JDK 25+ (o mesmo do `rodar.cmd`, que tem o `jpackage`).

**Jeito mais facil (Windows): dois cliques em `rodar.cmd`** (dentro de
`vtt-client`). Ele:

1. acha sozinho um JDK 25 ou mais novo (no `JAVA_HOME`, nos JDKs que o
   IntelliJ baixa em `%USERPROFILE%\.jdks`, ou em `C:\Program Files\Java`,
   Adoptium, Microsoft) -- o `java` padrao do Windows costuma ser o Java 8,
   que NAO serve;
2. usa o Maven Wrapper (`mvnw.cmd`), que baixa o Maven 3.9.9 sozinho na
   primeira vez (precisa de internet so nessa vez; depois fica em
   `%USERPROFILE%\.m2\wrapper`);
3. compila e abre a janela de escolha de mesa.

`rodar.cmd test` roda os testes.

No PowerShell, comandos da pasta atual precisam de `.\` na frente:
`.\rodar.cmd` (ou `.\rodar.cmd test`). Tem um `rodar.cmd` tambem na pasta
de cima (`vtt-caseiro-classes`), que so chama o de `vtt-client`.

### A tela

- **Barra de cima** (mestre): a **fila de cenas da sessao**: a cena atual (olho aberto = os jogadores veem; fechado =
  escondida) e as proximas da fila. Clicar numa abre pra todos; botao direito: abrir escondida ou tirar da fila;
  "▶" passa pra proxima e "+" leva pra Mundo > Cenas pra montar a fila. Online, as **bolinhas coloridas** mostram
  quem esta conectado (borda dourada = mestre).
- **Mapa** no centro, com quase a tela toda.
- **Ferramentas do mapa** numa faixa na borda esquerda do mapa (tokens, medir, desenho, pins, objetos, neblina,
  paredes; desfazer e ver tudo). O nome de cada uma aparece ao passar o mouse.
- **Pins do mapa** (botão de ajustes na faixa; no navegador, o botão "Pins"): tamanho dos pins e dos rótulos, nomes
  ligados ou não e **quais tipos aparecem** (só masmorras, só cidades...). Muda só a sua tela (e a TV); os tamanhos
  ficam lembrados, o filtro volta pra "Todos" ao reabrir. Procurar ou criar um lugar de um tipo escondido mostra o
  tipo de novo. Cada pin também tem o próprio **Tamanho** na janela dele, e esse vale pra todo mundo.
- **Perícias de monstro e NPC**: a ficha mostra as 18 pra rolar ("●" = treinada). Em "Editar monstro" e no NPC rápido
  dá pra marcar perícias (e, no editor, salvaguardas) treinadas: o bônus sai do atributo e do ND, ou é posto na mão.
- **Modos do mestre**, no pe dessa faixa: **Jogar** (conduzir a cena), **Preparar** (o que voce colocar, tokens e
  pins, nasce escondido dos jogadores; objetos ficam editaveis) e **Construir** (paredes, portas, luz, neblina).
  Um aviso no alto do mapa mostra quando voce esta preparando ou construindo.
- **Fila de turnos**: durante o combate, cartoes no canto de cima a direita do mapa com retrato, iniciativa, PV (quando voce pode ver)
  e condicoes; o da vez maior. Clicar no cartao mostra o token no mapa; o botao no fim passa a vez (mestre ou
  dono de quem esta na vez).
- **Anel do token**: botao direito no token abre botoes em volta dele: dano, cura, condicoes, mirar, ficha,
  iniciativa e (mestre) esconder/revelar. "..." abre o menu completo. Com varios tokens selecionados, o botao
  direito abre direto o menu com as acoes em grupo.
- **Chat: "Você · pública"** (ao lado de Vantagem/Desvantagem) junta duas escolhas:
  - **Falar como**: voce, um personagem seu ou (mestre) qualquer PdM/monstro do mapa. A fala do jogador sai como
    "Lyra (Ana)"; o servidor so aceita personagem que e mesmo do jogador.
  - **Rolagens**: publica, so pro mestre, so eu (rola aqui, ninguem mais ve) ou as cegas (so o mestre ve o
    resultado; quem rolou recebe o aviso). Vale pra todas as rolagens: chat, ficha, ataques.
- **Mundo > Cenas**: os icones no titulo criam cena, importam mapa (Azgaar, Watabou, Dungeondraft), criam
  pasta, salvam e abrem **"Configurar cena"** (grade, tamanho da casa, pes por casa e tamanho do mapa, numa
  janela propria). O resto esta no botao direito de cada cena.
- **Barra da direita**, uma so, com abas (icone + nome): **Mesa** (chat e rolagens), **Combate**, **Fichas**
  (fichas e grupo), **Mundo** (cenas e diario), **Som** e **Rede**. **Alt+1 a Alt+6** trocam de aba. Avisos: numero
  de mensagens novas na Mesa (com a barra em outra aba ou recolhida) e bolinha no Combate quando ha combate.
  Clicar de novo na aba aberta (ou em "»") recolhe a barra numa faixa de icones; o mapa fica com a tela toda.
- **Por dentro das abas**: cada secao e um cartao com o titulo e os icones de acao a direita (+ cria, lapis edita,
  lixeira apaga; o nome de cada um aparece na dica). Lista vazia diz o que fazer. No **Combate** aparece so o que
  serve na hora: sem combate, "Rolar e comecar" e "Comecar ja"; em combate, "Proximo turno" e "Encerrar". As
  acoes do mestre (salvaguarda, descansos, dificuldade) ficam numa grade 2x2.
- **Capa da mesa**: na tela de escolher mesa, botao direito no cartao > **"Escolher capa..."** (do computador ou
  por link), ou o botaozinho de imagem que aparece no canto da miniatura. A capa fica na pasta da mesa
  (`capa.png`/`capa.jpg`) e vai junto no backup. Sem capa, o cartao mostra a ultima cena mexida.
- **Faixa de ferramentas**: a dica de cada categoria mostra as teclas (1 a 9; Esc ou 0 desliga). A categoria
  aberta mostra uma caixa com o nome dela e "✕" pra fechar.

### Hospedar e entrar numa mesa

- **Mestre:** aba **Rede** (último ícone da barra da direita) > "Hospedar aqui". Senha da mesa, senha
  de mestre, criptografia (TLS) e ponte ficam em **"▸ Senhas, criptografia e ponte"**, logo abaixo.
- **Jogador:** na tela inicial, **"Entrar numa mesa online"** (nao precisa criar mesa antes: o
  programa guarda o que vier daquela mesa numa pasta escondida, `.online`, dentro da pasta das
  mesas). Ja dentro de uma mesa: painel **Rede** > "Entrar numa mesa online...". Pede o nome, o
  codigo ou convite da ponte (ou o endereco, pra entrar direto) e a senha, se tiver. O programa lembra o endereco, nunca a senha.

### Jogadores pelo navegador (sem instalar nada)

Quando voce hospeda (painel Rede > "Hospedar aqui"), o navegador entra pela **mesma porta do programa**
(**55055**): o servidor olha o comeco da conversa e sabe quem e quem. O painel Rede mostra o link
(ex.: `http://192.168.0.10:55055`) e um botao "Copiar link". Quem nao tem o programa abre esse link no
navegador -- PC ou celular, na mesma rede, pela Tailscale/ZeroTier ou pela internet -- e entra com o nome e
a senha da mesa. Pelo navegador da pra mover os proprios tokens, abrir portas, pingar, conversar, rolar dados,
rolar pela ficha (com condicoes e efeitos), mudar o proprio PV e ler o diario. Os sons tambem vem por ela.
**So existe uma porta pra liberar** no firewall ou no roteador. A porta seguinte (55056) ainda abre, so pra
links antigos; no programa, use sempre 55055.

### Conectar, desconectar e quem esta na mesa

- **Botao no alto da tela**: **Conectar** (entrar numa mesa ou abrir a sua), **Cancelar** enquanto tenta, e
  **Desconectar** / **Fechar mesa** (avisa se tem gente).
- O programa so diz que conectou **quando a mesa aceita**. Se nao der, mostra o motivo: senha errada, ninguem
  respondeu, conexao recusada, ou o endereco respondeu mas nao e uma mesa (porta errada, TLS ou versao diferente).
  Senha errada nao fica tentando de novo sozinha.
- **Ninguem precisa ser liberado pelo mestre.** Quem chega com a identificacao de outra pessoa (pasta copiada,
  configuracoes apagadas) entra na hora como uma pessoa nova, sem as fichas e tokens da outra. Se for a mesma
  pessoa, o mestre usa **Rede > "Reconhecer jogador..."** e devolve tudo.
- **Rede > "Tirar da mesa"**: desconecta o jogador escolhido, e o programa dele nao volta sozinho. Ele pode entrar
  de novo se quiser; pra impedir, troque a senha da mesa.
- **Fichas**: a ficha que um jogador cria, importa ou duplica vai na hora pro mestre. As que ele criou naquela mesa
  sem estar conectado vao quando ele entra. Quando o mestre reabre a mesa, as fichas dos jogadores e o grupo voltam
  pra todos. Fichas com o mesmo nome convivem (cada uma tem o seu arquivo).
- **Monstros** sao do mestre: jogador nao coloca, cria nem edita. Ele so abre a ficha de um monstro que o mestre
  mostrou, ou a de um token que ele controla.

### Jogar pela internet sem VPN (abrir a porta no roteador)

**Rede > "Abrir a porta no roteador"** pede ao roteador (por UPnP) pra deixar os jogadores entrarem pela internet,
sem Radmin nem outra VPN, e mostra o endereco pra passar a eles. Vem desligado. A porta abre por ate 1 hora, e
renovada enquanto a mesa esta aberta e fecha junto com ela. Use uma **senha da mesa**: com a porta aberta, qualquer
pessoa na internet pode tentar entrar (sem senha, o programa pergunta antes).

Pode nao funcionar por dois motivos, e o programa diz qual:

- **UPnP desligado** no roteador: ligue nas configuracoes dele ou abra a porta 55055 (TCP) na mao;
- **CGNAT**: o provedor divide um endereco entre varias casas, e ninguem de fora consegue chegar na sua. Nenhum
  programa resolve isso do seu lado: use o playit.gg, a ponte (abaixo) ou uma VPN, ou peca um IP publico.

### Jogar pela internet com criptografia (TLS)

No painel Rede, abra **"▸ Senhas, criptografia e ponte"** e marque **"Criptografar (TLS)"** antes
de "Hospedar aqui". O programa gera um certificado proprio (uma vez so, em `~/.vttcaseiro/tls`) e
mostra o **codigo da mesa** (ex.: `CE90 CE6F 6D58 C11A`). Quem conecta marca
**"Mesa criptografada (TLS)"** na janela "Entrar numa mesa online"; na primeira vez aparece o codigo pra conferir
com o mestre, e o programa lembra dele. Se um dia o codigo mudar, a conexao e
recusada com aviso. Pelo navegador o link vira `https://...`; o aviso de
"certificado nao confiavel" e esperado (certificado proprio) -- e so avancar.

### Jogar pela internet com playit.gg (o mais facil)

O [playit.gg](https://playit.gg) e um programa gratis que roda no PC do mestre e da um endereco
publico pra mesa: ninguem abre porta no roteador, nao precisa de servidor e os jogadores nao instalam
nada alem do Customizr.

1. Mestre: painel **Rede** > **"▸ Jogar pela internet com playit.gg"** > **"Baixar o playit.gg"**.
   Abra o playit e crie a conta quando ele pedir.
2. No site do playit: **Add Tunnel** > tipo **TCP** > porta local **55055** (a de "Hospedar aqui").
3. **"Hospedar aqui"** no Customizr, de preferencia **com senha da mesa** (pelo tunel, qualquer um
   com o endereco chega na tela de senha).
4. Cole o endereco que o playit mostrou (ex.: `algo.ply.gg:12345`) e clique em **"Testar e mostrar
   pros jogadores"**. O programa confere se a mesa responde pelo tunel.
5. Jogadores: **"Entrar numa mesa online"** e colam o endereco inteiro no campo Endereco (a porta
   se separa sozinha).

O playit precisa ficar aberto enquanto voces jogam. Os jogadores pelo navegador usam o mesmo tunel:
`http://algo.ply.gg:12345`.

### Ponte: jogar pela internet sem abrir porta

Pra quem nao quer abrir porta no roteador nem usar Tailscale: a **ponte** e um programinha do
Customizr que roda num servidor com porta aberta (um VPS barato ou uma camada gratuita de nuvem).
O mestre e os jogadores conectam NELA (de dentro pra fora, entao nenhum roteador atrapalha) e ela
liga um no outro pelo **codigo da mesa**. A mesa continua rodando no PC do mestre.

1. Dois cliques em **`Criar ponte do Customizr.cmd`** (pasta de cima): gera a pasta
   **`Customizr-Ponte`** com o `customizr-ponte.jar` (pequeno, so precisa de Java 25+) e um guia
   (`LEIA-ME.md`: rodar no Linux, como servico, Docker, liberar a porta 55070).
2. Mestre: painel **Rede** > "Hospedar aqui" > **"▸ Senhas, criptografia e ponte"** > endereco da
   ponte (ex.: `meuservidor.com`) e a **chave da ponte** (so os mestres tem) > **Abrir mesa na ponte** >
   **Copiar convite**. Das proximas vezes a mesa entra na ponte sozinha ao abrir.
3. Jogador: **"Entrar numa mesa online"** (tela inicial, ou painel Rede) > cola o convite
   (`K7P-Q2X@meuservidor.com`; depois da primeira vez, so o codigo `K7P-Q2X`); pelo navegador, `http://meuservidor.com:55070/?mesa=K7P-Q2X`.

No servidor Linux, `sudo bash instalar-no-servidor.sh` (vem na pasta da ponte) instala o Java se
faltar, copia pra `/opt/customizr-ponte`, cria a chave dos mestres e o limite de dados por mes
(`/etc/customizr-ponte.env`), cria o servico (liga sozinho no boot) e libera a porta.

Com TLS ligado, o jogo pelo programa vai criptografado de ponta a ponta (a ponte nao le nada).
Pelo navegador, o trecho ate a ponte e http. Os sons da mesa tambem passam pela ponte, e o
programa confere o hash de cada arquivo baixado (ninguem troca o som no caminho).

### Backup

Engrenagem **⚙** (barra de cima) > **"Exportar mesa inteira (backup)..."** gera um `.zip` com tudo
da mesa. Pra abrir em outro computador: tela de escolher mesa > **"Importar backup..."** (cria uma
mesa nova, nunca sobrescreve).

Na mesma janela ficam os **backups automaticos** (ao abrir a mesa e a cada 10 min, so quando algo
mudou; da pra mudar o intervalo ou desligar), **"Fazer backup agora"** e **"Restaurar backup..."**
(a copia vira uma mesa nova; a atual nao muda). E o **tema** do programa.

Ficam os 20 backups mais novos e, alem deles, o ultimo de cada dia dos ultimos 14 dias (da pra voltar pra "como estava
ontem"). **Copiar tambem pra outra pasta...**: cada backup vai tambem pra uma pasta sua (a do Google Drive, um pen
drive), numa subpasta com o nome da mesa e com as imagens e sons. Se o computador der problema: em outro, tela de mesas
> **Importar backup...** e escolha o .zip dessa pasta (as imagens e sons vem junto).

### Importar fichas (PDF ou JSON)

Painel **Fichas** > **"Importar..."**. Aceita:

- **PDF preenchivel**: a ficha oficial de 5e, a do D&D Beyond ("Exportar para PDF")
  e fichas parecidas, inclusive traduzidas. Le nome, classe/nivel, atributos, CA,
  PV, deslocamento, pericias e salvaguardas (a proficiencia e deduzida do numero),
  ataques, dinheiro, equipamento e os textos. PDF escaneado ou "impresso como
  imagem" nao tem os dados dentro: use JSON ou crie na mao.
- **PDF preenchivel de Tormenta20 ou Ordem Paranormal**: o Customizr reconhece pelos
  campos (PM/Divindade/Ladinagem = T20; NEX/PE/SAN/AGI/PRE = Ordem) e monta a ficha do
  sistema certo, com atributos, PV/PM/PE/SAN, Defesa, treino das pericias (deduzido do
  valor), ataques, poderes e inventario. Testado com fichas montadas no formato das
  comunitarias; se a sua tiver nomes de campo muito diferentes, avise.
- **JSON** do proprio Customizr ("Exportar ficha aberta (JSON)..."), ator do
  **Foundry VTT** (sistema dnd5e, "Export Data") e personagem do **D&D Beyond**.
  Do Foundry, o PV maximo, a CA e o bonus/dano das armas sao calculados como o
  proprio Foundry faz quando o arquivo nao traz o numero pronto.
- **Pelo navegador**: o jogador tambem importa (aba Ficha > "Importar ficha (PDF ou
  JSON)", ate 5 MB). A ficha chega pro mestre ja como sendo daquele jogador.

Antes de salvar aparece um resumo e o que conferir (ex.: CA que o D&D Beyond nao
manda pronta). A ficha importada vira uma ficha nova, do jogador que importou.

### Mesa na nuvem (24h)

A mesa pode morar no servidor 24h (a ponte com as mesas dentro): os jogadores entram quando quiserem, mesmo com o PC
do mestre desligado. Painel **Rede** > **"Pôr esta mesa no servidor online"** (ou so abrir a mesa). Como subir o servidor (Railway):
`nuvem/LEIA-ME.md`.

O servidor ja esta no ar no Railway (servico `mesa-24h`) e o endereco vem no programa.

**Online direto, sem configurar nada:** o mestre abre a mesa dele e ela vai pro servidor do Railway (a mesa roda
la, nao no PC). Ele entra nela como mestre desta mesma pasta e o que muda la volta pra ca. Da proxima vez volta
na mesma mesa (codigo e senha de mestre em `nuvem.properties`, gerados sozinhos: nao passe esse arquivo). Os
jogadores entram so com o codigo (programa ou navegador); o convite aparece no painel Rede. Sem chave, ate 40
mesas assim no servidor. Desliga em Rede > "Senhas, criptografia e ponte" > "Pôr a mesa no servidor online sozinho
ao abrir". Servidor com `PONTE_ABERTA=0` volta a pedir a chave (`PONTE_CHAVE`) pra tudo.

### Nova cena: imagem, geradores ou importar

Painel **Mapa** > **"Nova cena..."** (ou o cartao "Comece aqui" no mapa vazio) mostra tres caminhos:

- **Por uma imagem**: qualquer mapa em imagem do computador.
- **Geradores**: a **masmorra aqui no programa** (estilo donjon, regras 2024: salas, corredores, portas,
  escadas, encontros com o orcamento de XP do DMG 2024 e os monstros da mesa, armadilhas e tesouro; vira cena
  com paredes, pins ocultos com o conteudo de cada sala e o texto no Diario; mesma semente = mesma masmorra),
  a **cidade ou vila aqui no programa** (codigo nosso, nas mesmas ideias do Watabou: bairros, ruas, muralha
  com torres e portoes, castelo, templo, rio com pontes, fazendas; praca, templo, castelo, portoes, tavernas e
  lojas viram pins e o resumo vai pro Diario; mesma semente = mesma cidade), o **Azgaar** (o gerador vem dentro
  do instalador e abre sem internet; se faltar, abre o site) e o **Watabou** (cidade, vila e One Page Dungeon
  abrem o site; la voce exporta e depois usa "Importar").
- **Importar**: os formatos abaixo.

Mapas do **Dungeondraft** (ou de outro editor) no formato **Universal VTT** (`.dd2vtt`, `.uvtt`,
`.df2vtt`): no Dungeondraft, File > Export > Universal VTT, com imagem em PNG. No Customizr, Nova cena >
Importar > "Dungeondraft / Universal VTT". Vem a imagem, a grade, as paredes, as portas
(abertas ou fechadas) e as luzes, com a visao ja ligada.

Em **Nova cena > Importar**:

- **Watabou - One Page Dungeon** (watabou.github.io): botao direito no mapa >
  Export > **JSON**. Vira uma cena pronta: o Customizr desenha a masmorra (piso,
  grade, paredes, portas, porta secreta, escadas, agua, colunas e os numeros das
  notas), cria as **paredes e portas do sistema de visao** e manda o titulo, a
  historia e as notas pro Diario.
- **Watabou - cidades, vilas, cavernas etc.**: exporte como **PNG** e escolha a
  opcao de imagem.
- **Azgaar - criar um mundo agora** (também em Mundo > Cenas > menu do mundo): abre o **gerador do Azgaar** numa
  janela própria (Edge ou Chrome; sem eles, no navegador comum). Precisa de internet: é o site oficial. Crie o
  mundo e salve no computador (Save, ou Export > JSON > Full): o programa acha o arquivo na pasta **Downloads** e
  pergunta se quer importar. Ele olha só arquivos novos de mundo do Azgaar, por até 4 horas, e nada é importado
  sem você confirmar.
- **Azgaar - mundo** (o melhor jeito): o **`.map`** (no gerador: Save) ou o **JSON "Full"** (Export > JSON > Full).
  Dos dois o Customizr **desenha o mapa sozinho**, com costa, fronteiras, rios, estradas, cidades e nomes dos
  reinos, sem precisar do PNG (dá pra usar o PNG, se preferir o visual do gerador). A região de perto é
  redesenhada, então fica nítida. O `.map` traz também os **símbolos de relevo** que você pôs no gerador; sem eles
  (JSON e versões antigas) os símbolos saem do bioma e da altura. Se um `.map` vier num formato que não dá pra
  montar, ele pede o PNG, como antes. Desenhos (dá pra trocar depois em "Editar mundo"):
  - **Relevo, com montanhas e florestas** (sombra dos morros e símbolos de montanha, colina, árvores, deserto e
    pântano) ou **sem os símbolos**;
  - **Político**, com a cor de cada reino;
  - **Temperatura** e **Chuva**, com a escala de cores.
  Vem tudo que o gerador sabe do mundo:
  - **clima de cada lugar**: no mapa do mundo (ou numa região dele), o botão **Clima** no cartão de um pin mostra
    bioma, altitude, temperatura média, chuva, como é cada estação ali e o tempo de hoje. Dali dá pra **usar no
    calendário** (as estações da Campanha ficam com a temperatura e a chuva do lugar; desfaz com Ctrl+Z), **pôr o
    tempo de hoje no mapa** (chuva, neve, tempestade ou neblina, pra todos) ou **contar pra mesa**. Também em
    Mundo > Cenas > menu do mundo > "Clima de um lugar" e em Campanha > Calendário. Ao importar, as estações
    podem vir com o clima da maior capital (só vem marcado se você ainda não mexeu nelas). Bioma, altitude,
    temperatura e chuva são do Azgaar; a diferença entre as estações é estimada pela latitude;
  - **reinos viram Facções** na Campanha (forma de governo, capital, anotação, e de quem são amigos e inimigos
    pela diplomacia: aliado, guerra, rival, desconfiança, vassalo/suserano), escondidas até você revelar;
  - **cidades viram pins** (as 60 maiores, capitais primeiro, com reino, população, anotação e o link do
    gerador de cidade do Watabou);
  - **marcadores viram pins escondidos** (masmorra, taverna, templo, tesouro, perigo... pelo tipo), com a
    anotação de cada um;
  - **Diário**: descrição e ano do mundo, reinos, culturas, religiões e maiores cidades;
  - a **régua** já mede na escala do mundo e mostra a **viagem**: "120 km (75 mi) · a pé: 3 dias e 3 h ·
    rápido: 2 dias e 4 h" (8 h de marcha por dia; Espaço marca paradas pra somar um caminho). Vale pra qualquer
    cena com 500 pés ou mais por casa, e no navegador ao arrastar o token do grupo;
  - **nomes no estilo de cada cultura**: no NPC rápido, escolha a cultura (ex.: "Katalian · Hawaiian") e
    "Sugerir nome" inventa um nome que soa daquele povo, como o gerador faz (aprende das bases de nomes do JSON).
    Mundo do JSON importado antes: as culturas são lidas uma vez, sozinhas, na primeira vez que o NPC rápido abre;
  - opção de pôr o **calendário da Campanha no ano do mundo** (ex.: 4001 After the Callendar), mantendo dia, mês
    e hora.
  O mundo fica guardado na mesa. **Mundo > Cenas > "Região de um mundo"**: escolha uma cidade (ou marcador) e o
  tamanho, e a região em volta vira uma cena nova, com os pins de lá e a régua na escala certa (desenhada de perto;
  só é recortada do PNG quando não dá pra montar o desenho). Ler e desenhar um mundo grande leva alguns segundos e não
  trava a mesa.
  Lê `.map` das versões novas e antigas do gerador (compactado ou não).
  - **Nomes como rótulos da mesa** (ao importar ou abrir uma região): o desenho sai sem os nomes e cada nome
    de reino e de cidade vira um **rótulo** (pin do tipo "Rótulo": só o texto, do tamanho do mapa, cresce com o
    zoom). Arraste, renomeie, mude o tamanho da letra ou esconda dos jogadores; clicar no nome de uma cidade abre
    o cartão dela. Dá pra criar rótulos à mão também (ferramenta de pin, tipo "Rótulo").
  - **Mundo > Cenas > "Editar mundo"**: troca nome, nome completo e cor dos reinos e nome e população das
    cidades. O mapa e as regiões abertas dele são redesenhados, e os pins, rótulos e facções com o nome antigo
    passam pro novo (o que você já tinha renomeado à mão fica). As mudanças ficam guardadas na mesa; o arquivo do
    Azgaar não muda, e "Voltar tudo ao original" desfaz. Mundo de PNG (ou importado antes desta versão): só os
    nomes mudam, a imagem não é redesenhada.
- **Azgaar's Fantasy Map Generator** (só a imagem): Menu > Export > **PNG** (ou JPEG). Se
  quiser, escolha tambem o **JSON "Full"** do mesmo mundo: os reinos e as maiores
  cidades vao pro Diario e as capitais podem ser marcadas no mapa. A grade fica
  escondida e cada celula vale 1 milha na regua.

SVG nao abre (exporte PNG). Imagens grandes sao reduzidas sozinhas pra caber no
limite da mesa (4 MB, que tambem vai pela rede pros jogadores).

### Grade hexagonal e objetos no mapa

- **Tipo de grade** (Mundo > Cenas > ícone "Configurar cena", ou botão direito na cena atual da barra de cima): **Quadrada**, **Hexagonal** (hexagonos "em pe")
  ou **Sem grade**. No hex os tokens encaixam no centro do hexagono, as setas do teclado andam de
  hexagono em hexagono e a regua conta passos. Sem grade, o token fica onde soltar e a regua mede em
  linha reta. Os jogadores (inclusive no navegador) recebem a grade nova na hora.
- **Grade das cenas novas** (Configurar cena > "Cenas novas"): **Usar esta grade nas cenas novas** guarda o tipo de grade,
  o tamanho da casa, os pes por casa e se a grade aparece, e toda cena criada de uma imagem nesta mesa ja nasce assim.
  Mapas do Dungeondraft, Watabou e Azgaar continuam com a grade deles. **Voltar a grade do programa** esquece. Fica em
  `grade-padrao.json` na pasta da mesa.
- **Objetos** (barra do mapa > **Objetos**, so o mestre): imagens soltas por cima do fundo -- moveis,
  arvores, baus, carrocas. "Do computador..." (pode escolher varias; PNG com fundo transparente fica
  melhor) ou "Da galeria...". Com **Editar objetos** ligado: arraste pra mover (encaixa em meia casa;
  Alt solta livre), **Ctrl+roda** muda o tamanho, **Shift+roda** gira, e o botao direito tem tamanho
  em casas, girar, frente/fundo, esconder dos jogadores, travar, duplicar e apagar. Desligado, os
  objetos viram cenario e os cliques passam pro mapa.
- **Neblina em hexagonos**: com a grade hexagonal, revelar/cobrir e a memoria do "ja explorado"
  funcionam por hexagono (um clique = o hexagono do ponto; arrastar = os hexagonos com o centro
  dentro do retangulo). No navegador tambem.

### Fichas de Tormenta20 e Ordem Paranormal

Ao criar uma ficha ("Nova ficha..."), escolha o sistema: **D&D 5e (2024)**, **Tormenta20** ou
**Ordem Paranormal** (o ultimo escolhido fica marcado). Fichas antigas continuam D&D.

- **Tormenta20**: FOR, DES, CON, INT, SAB, CAR (anote o valor, ex. 14, ou ja o modificador, ex. +2),
  nivel, PV, PM e Defesa. Pericia = 1d20 + metade do nivel + atributo + treino (+2 ate o 6o nivel,
  +4 do 7o ao 14o, +6 do 15o) + outros.
- **Ordem Paranormal**: AGI, FOR, INT, PRE, VIG (0 a 5), NEX, PV, PE, SAN e Defesa. Teste = tantos
  d20 quanto o atributo, fica o maior (atributo 0: 2d20, fica o menor) + treino (treinado +5,
  veterano +10, expert +15). No chat: `3d20kh1+10` (kh = fica com o maior, kl = com o menor).
- Clique em atributo, pericia, ataque, dano ou critico pra rolar. Ataque usa uma pericia como teste
  ("Luta", "Pontaria", "Luta + 2") ou um bonus fixo.
- **Poderes com custo**: cada poder/ritual tem custo e recurso (ex.: 2 PM). **Usar** desconta e
  avisa no chat (e recusa se nao tiver o bastante); **Chat** so mostra. Nos recursos que nao sao PV
  (PM, PE, SAN) o botao **Perder...** aceita numero ou dado (ex.: `1d4` de Sanidade) e anuncia.
- O token ligado mostra o PV, a Defesa vale como CA nos ataques com alvo, e a iniciativa usa a pericia
  Iniciativa (na Ordem, varios d20). Pelo navegador o jogador ve a ficha e rola tudo.

### Chat, giro e regua de movimento

- **Rolagem no meio do texto**: `ataco com [[1d20+5]] e causo [[1d8+3]]` -- cada `[[...]]`
  vira o resultado em destaque (passe o mouse pra ver a conta). Quem rola e o servidor.
- **`/me acao`**: `/me saca a espada` aparece como "Ana saca a espada", em italico.
- **Cartoes de rolagem**: rolagem de dano/cura (sem d20) mostra botoes "Dano nos alvos",
  "Metade" e "Curar" direto no chat.
- **Rolar dano**: o cartao de um ataque (ficha, monstro, T20/Ordem) ganha o botao **Rolar dano**
  com o dano daquela arma. Se o d20 foi critico vira **Rolar dano critico** (dados dobrados).
- **Girar token**: com o token selecionado, **R** gira 45 graus (Shift+R volta); ou botao
  direito > Girar. So a imagem gira; nome e barras ficam retos.
- **Regua de movimento**: ao arrastar um token aparece a distancia (regra de 5e, diagonal
  conta 1). Verde = dentro do deslocamento da ficha/monstro; laranja = precisa de Disparada;
  vermelho = longe demais.

### Campanha: o caderno do mestre

Botao **Campanha** na barra de cima. Abas:

- **Jogadores**: XP e ouro em lancamentos (data, valor, motivo), nivel do D&D 5e pela XP, presencas e
  faltas. "+XP pra todos", "+PO pra todos", "Marcar presenca de todos" e "+ Jogadores conectados".
- **Calendario**: data e hora do mundo (meses, dias da semana, estacoes e lua configuraveis), "+10 min /
  +1 h / +8 h / +1 / +7 / +30 dias", clima do dia sorteado pela estacao (sempre o mesmo pra mesma data).
  **Eventos** marcados em datas avisam quando o tempo passa por eles (os visiveis vao pro chat). **Viagem**:
  distancia em km + ritmo (lento, normal, rapido) + terreno dificil = quanto tempo leva, e "Avancar esse
  tempo". Opcao **"A luz do mapa acompanha a hora"**: dia claro, entardecer e amanhecer em penumbra, noite escura.
- **PdMs**: nome, atitude com o grupo, onde esta, o que os jogadores sabem e os segredos (so o mestre).
- **Missoes**: numero, estado (ativa, pausada, completa, falhou), datas, quem deu, recompensa, objetivo, **etapas** (o
  mestre marca as feitas; na lista aparece "2/5 etapas" e os jogadores veem o andamento), resultado e notas do mestre.
- **Sessoes**: numero e data automaticos, resumo e link.
- **Anotacoes do mestre**: nunca saem do PC do mestre.
- **Tesouro** (so o mestre): parcelas preparadas antes da sessao (itens, moedas e XP). "Entregar..."
  escolhe pra quem vao os itens (uma ficha ou o inventario do grupo), divide as moedas entre as fichas
  marcadas e a XP entre os jogadores da Campanha, e avisa no chat.
  **Itens nao identificados**: no item, marque "Nao identificado" e escreva o nome que os jogadores
  veem ("espada de lamina avermelhada"). Na ficha deles entra so esse nome, sem valor; o nome verdadeiro
  fica so com o mestre. "Identificar" troca o nome na ficha de quem estiver com o item (mesmo que ele
  tenha passado pro grupo).
- **Encontros** (so o mestre): coloque os monstros no mapa como quer, selecione (Shift+clique ou caixa) e
  "Salvar selecao do mapa como encontro". Na hora, "Colocar no mapa" poe todos no meio da tela com a mesma
  formacao, escondidos (opcional) e com a iniciativa rolada.

Cada item tem **"Visivel aos jogadores"**: so o que estiver marcado vai pra eles (o servidor nem manda
o resto), e eles veem a mesma janela sem poder editar. Fica em `campanha.json` na pasta da mesa.

### Proxima sessao

**Campanha > Proxima sessao**: o mestre propoe ate 6 datas, escreve onde vai ser (ou o link da chamada) e um recado. Cada
jogador clica na propria linha: **Vou**, **Talvez** ou **Nao posso** (no navegador, o cartao "Proxima sessao"). Todos
veem as respostas, e cada um ve o horario **no fuso do proprio computador**.

- **Escolher** marca a data, avisa no chat e pergunta de novo so sobre ela. "Voltar as opcoes" desfaz.
- O mestre pode responder por quem nao esta online (clicando na linha ou em "Marcar que vai"). Quando a pessoa responde,
  vale o que ela disse.
- **Copiar convite** gera um texto pro WhatsApp ou Discord, e **Salvar no calendario (.ics)** funciona nos calendarios
  mais usados.
- **Ja aconteceu** registra a sessao na aba Sessoes e limpa o planejamento.
- O jogador so responde **conectado na mesa, com o mestre online**. Quem ainda nao respondeu recebe um aviso no chat ao
  entrar. O servidor usa o jogador conectado (ninguem responde pelos outros), e quem so assiste nao responde. Quem grava e
  o programa que hospeda a mesa.

### Progresso (relogios e desafios em grupo)

**Campanha > Progresso** tem dois tipos, que podem aparecer **em cima do mapa** (no programa, na TV e no navegador):

- **Relogio**: um circulo de 2 a 12 partes pra algo que avanca aos poucos (um ritual, a guarda chegando). Pode ser marcado
  como ameaca (vermelho).
- **Desafio em grupo**: conta sucessos e falhas, guarda quem tentou e como, e termina no limite que chegar primeiro. A CD
  so vai pros jogadores se o mestre marcar.

Comeca **escondido**: so vai pros jogadores com "Visivel aos jogadores" marcado, e as anotacoes do mestre nunca vao. O
mestre avanca pelo painel do mapa ou pela Campanha, e da pra voltar ou desfazer. Cada tentativa do desafio e o fim dos
dois aparecem no chat (dos escondidos, so pro mestre). O programa nao rola nada sozinho: quem marca o resultado e o mestre.
Cabem 4 em cima do mapa (menos numa tela pequena do navegador); todos ficam na Campanha (ou no cartao "Progresso" do navegador).

### Cenas de historia

**Campanha > Cenas** (so o mestre) prepara cenas com imagem, titulo, texto, ate 6 retratos (a esquerda ou a direita) e uma
musica dos Sons da mesa. **Mostrar pra todos** poe a cena por cima do mapa no programa, na TV e no navegador; quem entra
depois tambem ve. Cada um pode esconder so pra si, e qualquer mestre encerra.

- As cenas preparadas nunca vao junto com a Campanha. Ao mostrar, vai so o que aparece na tela (as anotacoes nao).
- Encerrar volta a musica em loop que tocava antes (uma lista em sequencia e parada e nao volta). Se o mestre trocou a
  musica no meio, fica a que ele escolheu. Pelo navegador, encerrar a cena nao mexe na musica.

### Andares na mesma cena

Clique no nome da cena atual (no alto) > **Andares...** (ou em "Configurar cena"): ate 10 andares com o mesmo tamanho, a
mesma grade e o mesmo combate. Cada um tem a sua imagem, paredes, luzes, objetos, pins, zonas, desenhos e neblina. Cenas
sem andares continuam iguais.

- O mestre troca de andar nos botoes da direita do mapa, e o que ele poe no mapa fica no andar da tela. **Botao direito no
  token > Levar pro andar** move o token (ou todos os escolhidos).
- **Escada**: crie uma zona de portal e escolha o **Andar**. Quem entra vai pro outro andar, no mesmo lugar (no programa de
  quem hospeda, com essa cena aberta).
- **Cada jogador ve o andar do token dele** (com tokens em varios andares, ele escolhe). Quem nao tem token ou so assiste
  acompanha a maior parte do grupo. O servidor nao manda os tokens dos outros andares, e o jogador nao troca o proprio
  andar. A TV so segue o mestre onde ha jogadores.
- Paredes, luz, visao, auras, areas, terreno dificil e zonas valem so no proprio andar. A cor da luz da cena (clara,
  penumbra ou escura) vale pra todos. Limpar paredes e neblina vale so no andar da tela; "apagar todos os desenhos" vale
  pra cena toda, e os pings aparecem em todos os andares.
- Os nomes e as imagens dos andares vao pro computador de todos, como a imagem do mapa, mas so aparecem pra quem esta la.

### Invocacoes e transformacoes

Botao direito num token (so o mestre):

- **Invocar criaturas...**: escolhe um monstro da mesa e quantas. Elas aparecem em volta, sem ficar em cima de outros
  tokens (as paredes nao contam: confira o lugar), com o mesmo dono de quem invocou. A iniciativa pode ser a mesma, rolada
  ou nenhuma. Se dependem da concentracao, o mestre recebe um aviso quando ela para. **Dispensar invocacoes** tira todas.
- **Transformar em...**: imagem, tamanho, visao no escuro, deslocamento, ataques, CA, resistencias e salvaguardas passam a
  ser da forma; o PV continua o mesmo. As opcoes Polymorph e Wild Shape ja vem preenchidas (no Wild Shape, confira os PV
  temporarios, que sao o nivel de Druid, e as proficiencias). Testes de pericia e iniciativa continuam os da ficha.
  **Voltar a forma original** devolve tudo. Se os PV temporarios da forma acabam, o mestre recebe um aviso; nada volta
  sozinho.
- A aparencia original fica so com o mestre (na Campanha), pra um disfarce nao ser descoberto. Quem controla o token ve a
  ficha e os ataques da forma se o monstro estiver visivel aos jogadores.

### Quem controla um token

So o mestre, numa mesa em rede: botao direito no token (ou no nome dele na lista de iniciativa) > **Dar controle a...**.
A lista mostra quem e o dono agora. Opcoes:

- **ninguem (so o mestre)**;
- **um jogador**: ele move e mexe no token, e a ficha ligada passa pra ele;
- **todos os jogadores**: qualquer jogador (no programa ou no navegador) move e mexe, bom pra carroca, barco ou bau. A
  ficha ligada continua com quem ja era dono, ninguem enxerga pelos olhos do token, espectador nao mexe e so o mestre tira
  do mapa.

So aparecem os jogadores conectados agora (o programa so conhece quem ja entrou na mesa).

### Token que segue outro

Botao direito num token seu > **Seguir outro token...**: familiar, montaria, carroca ou escolta passa a andar junto. Quando
quem vai na frente anda, quem segue anda o mesmo tanto (e quem segue esse tambem). Arrastar quem segue muda so a distancia
dele. **Parar de seguir** desfaz. Ctrl+Z no movimento de quem vai na frente traz quem segue junto. So no mesmo andar; ninguem segue a si mesmo nem em circulo, e um jogador nao segue um
token escondido. Em rede, quem leva junto e a mesa do mestre, entao funciona pra quem joga pelo navegador tambem. Na
pagina do navegador, tocar no seu token mostra **Seguir...** (e **Seguindo X ✕** pra parar) na barra de baixo.

### Pausa e limites da mesa

O botao **Pausa** (no alto) e o cartao "Pausa e limites" do navegador servem pra todos:

- **Pedir pausa** mostra um aviso pra mesa inteira (e na TV), sem mostrar quem pediu. O relogio do turno para junto.
  So o mestre continua o jogo.
- **Limites da mesa**: assuntos que **nao entram no jogo** ou que ficam **so fora de cena**. Todos leem; quem escreve nao
  aparece. O servidor repassa uma mensagem nova, sem o nome nem a conexao de quem mandou, e a lista fica em ordem
  alfabetica. Numa mesa pequena, ainda da pra alguem adivinhar pelo assunto ou pela hora.
- Quem escreveu pode tirar o seu (no mesmo computador ou navegador), e o mestre que hospeda pode tirar qualquer um. Pra
  escrever, e preciso estar na mesa com o mestre online. Quem so assiste ve a lista e a pausa, mas nao escreve nem pede.

### Mapa de relacoes

**Campanha > Relacoes** desenha quem se liga a quem: personagens, PdMs e faccoes que ja estao nas outras abas. O mestre
arrasta cada um pro lugar, escreve a relacao e escolhe se ela e boa, neutra ou ruim. O PdM com o nome de uma faccao no
campo "Faccao" aparece ligado a ela sozinho.

- Cada ligacao comeca **escondida** (tracejada). Pros jogadores so vai a marcada com "Jogadores veem" **e** com os dois
  lados visiveis. **Ver como os jogadores** mostra exatamente o que eles recebem.
- "Mostrar ligacoes de" deixa so uma pessoa e quem se liga a ela. No navegador, as ligacoes aparecem como lista.

### Entre aventuras

**Campanha > Entre aventuras** acompanha treino, pesquisa, fabricacao, trabalho e outras atividades de cada personagem:
quantos dias leva, quantos ja foram, quanto custa e o resultado (quem escreve e o mestre; nada e sorteado).

- **Passar os dias pra todos** avanca todas as que nao estao paradas e, se quiser, o calendario junto. As visiveis que
  terminam aparecem no chat.
- **Calcular fabricacao (5e)** preenche dias e custo de um item comum, de uma Potion of Healing ou de um Spell Scroll
  (SRD 5.2.1). Ferramentas e proficiencia quem confere e o mestre.
- **Lancar custo no ouro** desconta uma vez no ouro da aba Jogadores (a ficha nao muda).
- Jogadores so veem as visiveis, sem as anotacoes do mestre (no navegador, o cartao "Entre aventuras").

### Modelos de ficha (PDF editavel)

Qualquer ficha em PDF **preenchivel** (a oficial do seu sistema: Old Dragon, Tormenta, 5e, o que for) vira um
modelo. Ao criar uma ficha ("Nova ficha..." ou "Novo monstro / PdM...") escolha o modelo: os sistemas prontos
(D&D 5e, Tormenta20, Ordem Paranormal; editor de monstro do 5e) ou um modelo de PDF da mesa. A opcao
"Importar modelo de PDF editavel..." aparece na mesma lista; tambem da pra gerenciar em Fichas > Mais >
"Modelos de ficha (PDF editavel)...".

- A ficha mostra **a propria pagina do PDF** com os campos editaveis no mesmo lugar (zoom no alto da janela).
- Na importacao o programa adivinha quais campos sao **nome, PV atuais, PV maximos, CA, iniciativa e
  deslocamento** (da pra conferir e trocar): esses ligam a ficha ao token e ao rastreador. Dano no token
  muda o PV no PDF, e escrever o PV no PDF muda o token.
- Botao direito num campo com numero: **rolar d20 + o valor**.
- **"Exportar PDF preenchido..."** salva o PDF original com tudo que foi escrito (pra imprimir ou mandar).
- As paginas viram imagens da mesa e o modelo vai junto dentro de cada ficha: os jogadores veem a ficha
  igual, mesmo sem ter o PDF. Modulos levam as fichas de modelo com as paginas.

### Auras

Botao direito no token > **"Auras..."**: um efeito (no mesmo formato dos efeitos, ex.: `Aura de Protecao
[salv+3]` ou `Bencao`), o raio em pes e pra quem vale (aliados, inimigos ou todos; "vale pra ele tambem").
Quem entra no raio ganha o efeito sozinho (aparece como "... (aura de Fulano)" e conta nas rolagens); quem
sai perde. O circulo tracejado mostra o alcance. Quem calcula e o programa do mestre.

### Nomes sortidos pros monstros

Colocar o mesmo monstro de novo no mapa da "Goblin Feroz", "Goblin de Olho Vermelho"... em vez de
"Goblin 2". Da pra desligar na engrenagem (Monstros).

### Modulos: levar conteudo pra outra mesa

Engrenagem > **"Exportar modulo..."**: marque cenas, monstros, fichas, o diario e o conteudo do mestre da
Campanha (PdMs, aventuras, tesouro, encontros). Gera um arquivo `.customizr-modulo` com as imagens.
**"Importar modulo..."** junta tudo na mesa aberta sem apagar nada (nome repetido vira "Nome 2"; fichas
chegam sem dono).

### Temas

Engrenagem > tema: Fogueira (padrao), Claro, Escuro, Ordem Paranormal, Starfinder, Cyberpunk RED,
Apocalypse World, **D&D: Livro do Jogador**, **Old Dragon: Regras Basicas**, **Tormenta20: Livro Basico**, **Orgulho**
e **Noir**.

- Os tres temas dos livros usam as cores mais marcantes da capa do livro principal (so cores e fonte, nada de logo
  ou arte): D&D 2024 com a noite cor de ameixa, a lombada vermelha e o dourado do dragao; Old Dragon 2 com o ceu
  azul-aco e o laranja do dragao de fogo; Tormenta20 com a tempestade carmim, o laranja-dourado do titulo e a magia
  turquesa.
- **Orgulho**: homenagem ao mes do Orgulho LGBTQIA+, claro e limpo, com as seis cores da bandeira so nos detalhes
  (faixa embaixo da barra de cima, aba escolhida, mesa escolhida e a lateral da tela de escolher mesa).
- **Noir**: filme policial em preto e branco, tons de cinza e um unico vermelho pra perigo.

### Grupo dividido: cada jogador numa cena

Online, o mestre clica na **bolinha de um jogador** (barra de cima) > **"Levar <nome> pra cena..."** e escolhe a
cena. So aquele jogador vai pra la; o resto do grupo continua na cena aberta e nao ve nada do que acontece na outra
(nem tokens, nem rolagens de mapa, nem pings). A bolinha de quem esta separado fica tracejada.

- **"Ver a cena de <nome>"** (na mesma bolinha): o mestre passa a olhar a cena separada e mexe nela normalmente. Uma
  faixa no alto avisa "Cena separada" com o botao **"Voltar pro grupo"**.
- **"Trazer <nome> de volta pro grupo"**: o jogador volta pra cena do grupo. A cena separada que ficou vazia volta
  pro programa do mestre e e salva sozinha, com tudo que mudou nela.
- Abrir pra todos (Mundo > Cenas) a cena onde alguem ja estava sozinho junta o grupo la, com o que ja mudou.

### "Olhem aqui" e camera guiada

- **Shift+Alt+clique** no mapa (mestre, online): a tela de todos desliza ate aquele ponto, com o ping. Alt+clique
  sozinho continua sendo o ping comum (de qualquer um), sem mexer na tela de ninguem.
- **Guiar a camera** (icone de olho na barra de cima, so o mestre online): os jogadores passam a ver o mesmo pedaco
  do mapa que o mestre, com o mesmo zoom, e nao conseguem arrastar nem dar zoom ate o mestre soltar. Aparece o aviso
  "O mestre esta guiando a camera". Quem entra no meio ja chega com a camera guiada. Bom pra narrar uma cena.

### Barra de acoes do token

Escolha **um token seu** (clique nele) e aparece embaixo do mapa uma faixa com os ataques e magias da ficha:

- **Ataque**: acerto e dano num clique (critico dobra os dados, falha critica nao rola dano); com alvos marcados
  (Ctrl+clique no token), compara com a CA de cada um. **Shift+clique** = vantagem, **Ctrl+clique** = desvantagem.
- **Magia** com dados, ataque ou salvaguarda: conjura como pela ficha (escolhe e gasta o espaco, concentracao, dados).
- No fim: rolar iniciativa e abrir a ficha. Mais de 8 itens: o resto vai pro menu "Mais".
- O mestre ve a barra dos monstros tambem (acoes com acerto ou dano do bloco do monstro; rolagem escondida, como
  na ficha do monstro).

### Faccoes, linha do tempo e PdM sorteado (Campanha)

- **Faccoes**: guilda, culto, reino... com a reputacao do grupo (de "Inimigos jurados" a "Herois"), de quem sao amigas
  e inimigas, o que os jogadores sabem e os segredos. Os PdMs ganharam os campos **Faccao** e **Relacoes**; a faccao
  mostra quais PdMs sao dela.
- **Linha do tempo**: os acontecimentos da campanha na data do mundo (o novo ja vem com a data de hoje do calendario),
  em ordem. Escondidos ate marcar visivel.
- **Sortear PdM** (aba PdMs, mestre): nome, ocupacao, aparencia, jeito e o que quer, e um segredo nas anotacoes do
  mestre. Nasce escondido; edite a vontade.

### Estatisticas dos dados

Botao **Dados** embaixo do chat: por pessoa, quantos d20, a media do dado e quantos 20 e 1 naturais, desta sessao e de
todo o historico do chat da mesa. "Mandar a da sessao pro chat" mostra pra todos (mais sortudo e mais 20 naturais).
Rolagem escondida fica de fora.

### Escudo do mestre

Combate > Mestre > **Escudo do mestre**: o grupo inteiro numa tabela: PV (e temporarios), CA, Percepcao, Intuicao e
Investigacao passivas, CD de magia, idiomas e condicoes de cada personagem. Grupo = fichas com token na cena + as da
party. "Atualizar" refaz com os numeros de agora.

### Lojas

Fichas > **Lojas (comprar e vender)**. O mestre (ou quem joga sozinho) cria lojas, poe itens com preco (em po) e
estoque (vazio = sem fim), escolhe quanto a loja paga quando o jogador vende (padrao: metade) e marca **Aberta pros
jogadores**. O jogador abre a mesma janela, escolhe a ficha e compra ou vende: o pedido vai pro programa do mestre, que
tira o dinheiro, poe o item no inventario, baixa o estoque e avisa no chat. Sem dinheiro ou sem estoque, o jogador
recebe um sussurro dizendo o porque. So vale com a propria ficha (o servidor recusa pedido com a ficha de outro).

**No navegador**: aba Mesa > **Lojas** (aparece quando o mestre abre alguma). Mostra os itens com preco e estoque, as
moedas da sua ficha e o que ela tem pra vender (com quanto a loja paga). O pedido vai pro mestre como no programa.

### Idiomas no chat

**/em Elvish texto** (ou /idioma; idioma com espaco entre aspas: /em "Deep Speech" texto): quem tem o idioma na ficha
(ou e o mestre) le normal, com "[Elvish]" na frente; os outros recebem as palavras embaralhadas -- o texto certo nem
sai do servidor. A mesma palavra embaralha sempre igual. Funciona no navegador tambem.

### Enquetes

**/votar Pergunta? | Opcao 1 | Opcao 2** (ou opcoes entre aspas): vira um cartao no chat; cada um clica pra votar (da
pra trocar) e as contas aparecem na hora, pra todos (programa e navegador). Ate 10 opcoes; quem entra depois ve as
enquetes abertas.

### Ausente

**/ausente** (ou /afk), com um recado opcional (**/ausente volto em 10 min**): avisa no chat e a sua bolinha fica apagada
no alto, com o recado na dica. **/voltei**, ou mandar qualquer mensagem, tira. No programa, clicar na propria bolinha faz o
mesmo. Funciona no navegador (o recado aparece na lista de quem esta na mesa). Sem rede, so explica.

### Atalhos de imagem no chat

Botao direito no botao de imagem do chat > **Atalhos de imagem...** > **Adicionar**: escolha uma imagem e um nome. Depois,
**::nome::** no meio de uma mensagem manda essa imagem, e o resto do texto vai de legenda ("boa ::risada::"). O mesmo menu
manda um atalho com um clique. Os atalhos ficam nesta mesa, neste computador (`atalhos-imagem.json`), como as macros: cada
um tem os seus. Os do **mestre** valem pra todos quando ele hospeda: quem nao tem um atalho com aquele nome (inclusive no
navegador) manda ::nome:: e sai a imagem do mestre.

### Marca da vez

No combate, o token de quem esta na vez ganha um **anel dourado pulsando** (programa e navegador). Em Combate, **Levar a
tela ate quem esta na vez** faz a vista ir ate ele a cada turno (so na sua tela; fica guardado).

### Luz que tremula

Botao direito numa luz do mapa > **Tremular (tocha, fogueira)**; num token, **Visao e luz... > A luz tremula**. O brilho
oscila na tela de todos, no programa e no navegador; o alcance da luz (o que cada um enxerga) nao muda.

### Visao em cone

Botao direito no token > **Visao e luz...** > **Abertura da visao (graus)**: 360 ve em volta (o normal); menos que
isso, so ve o que esta na frente, pra onde o token olha (a setinha; escolha em **Olhando para**, ali mesmo ou no menu do
token). O token sempre ve as casas encostadas nele, e a visao as cegas continua em volta. Vale na tela, no que o
servidor manda pra cada jogador, na neblina que a visao revela e na pagina do navegador.

### Som preso no mapa

Ferramenta **Som** (grupo Paredes, so o mestre): clique no mapa e escolha um som da biblioteca (aba Som > Adicionar),
o raio em pes e o volume. Ele toca em loop pra quem chegar perto: cheio em cima, sumindo no fim do raio. Parede ou porta
fechada no meio abafa (janela abafa menos; desligue em "Atravessar paredes" pra sino ou trovao). Cada um ouve pela
distancia do proprio token; o mestre pelo token selecionado ou, sem nenhum, pelo meio da tela. O volume de **Ambiente**
de cada um vale aqui. Arraste o alto-falante pra mover; botao direito: ligar/desligar, editar, tirar. A pagina do
navegador tambem toca (mesma conta, pelo volume de Ambiente dela; o navegador pede um toque na pagina antes do primeiro
som).

### Tipos de parede

No grupo **Paredes** (so o mestre): **Parede** tapa a vista e bloqueia o passo; **Porta** so quando fechada; **Janela**
(serve pra grade, rio, abismo) deixa ver e nao deixa passar; **Cortina** (nevoa, fumaca, mato alto, ilusao) tapa a vista
e deixa passar. Botao direito numa parede > Tipo troca entre eles. A cortina aparece roxa tracejada pro mestre, nao abafa
som e a pagina do navegador segue as mesmas regras.

### Barras extras no token

Botao direito no token > **Barras extras (ki, furia, municao...)** (dono ou mestre): ate 4 barras alem da de PV, cada
uma com nome, valor, maximo e cor. Ficam empilhadas logo abaixo da barra de PV e aparecem no balao do token. Sem
"todos veem", so o mestre e quem controla o token enxergam a barra. Vale pra mesa toda e pra pagina do navegador
(la so mostra; muda pelo programa). Ctrl+Z desfaz.

### Tokens deslizam

Quando um token anda (arrastado, por teclado ou pela rede), ele desliza ate a casa nova em vez de pular. Pulos maiores
que 30 casas (teleporte, troca de cena) continuam instantaneos. Desliga na engrenagem > "Tokens deslizam ao andar"; na
pagina do navegador, no cartao Som.

### Alinhar a grade com o desenho do mapa

Configurar cena > **Alinhar com o desenho do mapa...** (grade quadrada): arraste um retangulo por cima de algumas casas
desenhadas na imagem, de linha a linha (quanto mais casas, mais certo), e diga quantas sao. A grade da mesa fica do
tamanho delas; se a grade do desenho nao comeca no canto, a sobra da borda de cima e da esquerda e cortada da imagem
(Ctrl+Z desfaz). Paredes e tokens que ja estavam no mapa nao andam junto: alinhe antes de montar a cena.

### Mouse dos outros

Online, cada um ve a setinha do mouse dos outros no mapa, com o nome e uma cor (some parada ou fora do mapa). Na
engrenagem: **Mostrar o meu mouse no mapa pros outros** e **Ver o mouse dos outros** (cada um decide o seu).
Na pagina do navegador, as mesmas duas opcoes ficam no cartao do Som (celular nao manda o dedo).

### Dividir o tesouro

Party > Bau do grupo > **Dividir o tesouro...** (so o mestre): marque quem entra na divisao das moedas, escolha pra quem
vai a sobra que nao divide (ou deixe no bau) e, pra cada item do bau, quem leva a pilha. Tudo de uma vez, com aviso no
chat.

### Conjuntos prontos

Mapa > Paredes > **Conjuntos** (so o mestre): **Guardar uma area** e arrastar um retangulo guarda os objetos, paredes,
portas e luzes de dentro (tokens nao). **Carimbar: nome** mostra o contorno do conjunto seguindo o mouse e poe o conjunto a cada clique, com o canto de cima na casa clicada,
no andar que esta na tela; Esc para, Ctrl+Z tira o ultimo. Portas voltam fechadas. Ficam em `conjuntos/` na pasta da mesa.

### Neblina explorada

O que os tokens dos jogadores ja viram fica em penumbra (o mapa aparece, os tokens nao). Com **Visao > Neblina pela visao**
ligada, isso fica guardado na cena: reabrindo a mesa ou voltando pra cena, o explorado continua (programa e navegador).
Sem essa opcao, o explorado vale so ate fechar.

### Dados 3D

Cada rolagem mostra os dados rolando em 3D (d4, d6, d8, d10, d12 e d20 com o formato de cada um) e parando no valor que
saiu; o 20 natural brilha verde, o 1 vermelho e o dado descartado (vantagem/desvantagem) fica apagado. No jeito padrao,
**rolando pelo mapa**, eles sao jogados pela borda de baixo, atravessam o mapa girando, batem nas beiradas e um no outro,
param e mostram o numero (por cima de tudo, sem pegar clique). Com a ficha (ou outra janela) na frente, aparecem em fila
por cima dela. Aba **Som > Dados** (so nesta maquina): ligar/desligar,
**3D ou chapado** (computador sem 3D fica chapado), **cor** (vermelho, azul, verde, roxo, preto, branco, dourado ou a **cor
do jogador**, cada um com a sua), **tamanho**, **rolando pelo mapa, embaixo ou no meio**, mostrar ou nao as rolagens dos outros, e **Testar**.
Na pagina do navegador os dados tambem rolam pelo mapa (a mesma conta); em **Som** da pra trocar por **em fila embaixo**.

### Efeitos visuais de magia

Lancar uma magia pela ficha mostra um efeito no mapa pra todos (programa e navegador), na cor do tipo de dano: **explosao**
onde a area foi solta (cone e linha: um raio na direcao), **raio** de quem lancou ate cada alvo nas magias de ataque e de
dano direto, e **brilho** verde na cura ou neutro nas magias sem dado. Dano ou cura rolado a mao e aplicado pelos botoes
do chat nos alvos marcados tambem mostra o efeito em cada alvo. Quem nao enxerga o lugar nao ve o efeito. Desliga
na engrenagem > **Efeitos visuais de magia** (so pra voce).

### Copiar e colar tokens

Escolha um ou varios tokens (Shift+clique) e **Ctrl+C**; **Ctrl+V** cola uma casa ao lado, com numero no nome ("Goblin 2",
"Goblin 3"). Cada Ctrl+V cola de novo, mais uma casa pro lado. Online, so o mestre cola.

### Quem fica por cima

Botao direito no token > ... > **Ordem**: "Trazer pra frente" (fica por cima) ou "Mandar pra tras" (fica por baixo),
pra quando um token esta em cima do outro. Vale pra todos e fica salvo na cena.

### Invisivel pros outros jogadores

Dois jeitos de sumir com um token:
- **Esconder dos jogadores** (botao direito > ... ou tecla H, so o mestre): ninguem alem do mestre recebe o token
  (monstro escondido, emboscada).
- **Condicao Invisivel** (Condicoes > Invisivel): os outros jogadores nem recebem o token; o dono e o mestre continuam
  vendo, meio transparente. Tirou a condicao, ele aparece pra todos.

### Procurar em tudo (Ctrl+K)

Botão **Procurar** no alto (ou **Ctrl+K**): uma caixa só pra achar ficha, monstro/PdM, cena, lugar da cena aberta
(pin ou rótulo), página do Diário, PdM/facção/missão da Campanha e entrada do compêndio (magia, item, talento...).
Sem ligar pra acento ou maiúscula; o que começa com o texto vem primeiro. Setas escolhem, Enter abre do mesmo jeito
que a lista daquilo abriria (a cena troca, a ficha abre, o lugar centraliza com um ping, a Campanha abre na aba
certa). Jogador só acha o que vê.

### No navegador: régua e procurar lugar

Na barra do mapa da página web: **Régua** (arraste pra medir; em mapa de mundo mostra km/mi e dias de viagem, igual
ao programa) e a caixa **Procurar lugar** (lista os pins e rótulos que você vê; escolher leva a tela até lá com um
ping só na sua tela).

### Procurar no mapa

Lupa na faixa de ferramentas (ou **Ctrl+F**): digite parte do nome (sem ligar pra acento ou maiúscula) e escolha;
a tela vai até o pin ou rótulo e marca com um ping (só na sua tela). Jogador só acha o que vê.

### Regua com paradas

Medindo (ferramenta Medir) ou arrastando um token, aperte **Espaco** pra marcar uma parada: a regua passa a somar o
caminho todo (contornar uma parede, dobrar uma esquina), com terreno dificil contando em dobro.

### Desenhar formas

Ferramentas de desenho: **Retangulo** (de um canto ao outro), **Circulo** (do centro a borda) e **Seta** (de onde pra
onde), alem do lapis e do texto. Usam a cor escolhida, vao pra todos e a borracha apaga.

### Clima no mapa

Clique na cena atual (barra de cima) > **Clima no mapa**: chuva, tempestade (com raios), neve, neblina ou cinzas e
brasas, animados por cima do mapa pra todos (programa e navegador). Fica salvo na cena.

### Tela da mesa pra TV (jogo presencial)

Botao **TV** na barra de cima (mestre, ou jogando sozinho): abre uma segunda janela com o mapa como os jogadores veem
(visao do grupo, escuro, neblina, sem o que esta oculto, sem zonas nem paredes), seguindo a camera do mestre e com o
clima. Arraste pra TV ou segundo monitor e de **clique duplo** (ou F11) pra tela cheia; Esc sai.

### Formato do token

Botao direito no token > ... > **Formato**: quadrado (o de sempre), redondo, hexagono ou octogono. A imagem e
recortada no formato, com um contorno fino, e o anel de selecao acompanha. Vale pra todos (vai pela rede, fica salvo
na cena e aparece igual no navegador). Funciona em qualquer tamanho (2x2, 3x3...).

### Tamanho do token

Botao direito no token > ... > **Tamanho**: **Miudo** (meia casa, o Tiny do 5e; encaixa de meia em meia casa, cabem
4 numa casa), Pequeno/Medio (1x1), Grande, Enorme, Imenso, ou **Personalizado...**: largura e altura livres de meia em
meia casa, de 0,5 a 20 (criatura colossal, carroca 2x3, enxame). Monstro e ficha com tamanho Miudo/Tiny ja nascem com
meia casa. Cenas antigas abrem igual.

### Tamanho da interface

Engrenagem > Aparencia > **Tamanho da interface**: 90% a 175% (letras, botoes e janelas juntos, em cima da escala do
Windows). Vale na proxima vez que o programa abrir.

### Resumo da sessao

Botao **Resumo** embaixo do chat: junta o que aconteceu desde que a mesa abriu (cenas, combates e rodadas, criticos e
falhas criticas, dano aplicado, quem caiu, tesouro/XP, cartas e tabelas, quem mais falou) num texto pra editar,
**Copiar** ou **Guardar em Campanha > Sessoes** (mestre). Rolagem escondida e sussurro ficam de fora.

### Grupos na iniciativa

Combate > Mestre > **Agrupar monstros iguais**: monstros da mesma ficha ("4 Goblins") rolam uma iniciativa so,
aparecem numa linha ("Goblin x4") na lista e na fila de turnos e jogam no mesmo turno. Vale na proxima
"Rolar e comecar".

### Tabelas com dados e tabelas dentro

Nas tabelas aleatorias (Diario), os dados que aparecem no resultado ja saem rolados ("2d4+1 lobos" vira
"2d4+1 [6] lobos") e `[[Outra tabela]]` sorteia a outra tabela no lugar (ate 4 uma dentro da outra).

### Moedas do bau e XP (Party)

- **Moedas no bau**: aparece embaixo do Bau do grupo (o tesouro entregue ao "Grupo" cai aqui). O botao do grupo
  divide as moedas igualmente entre os membros (mestre); a sobra que nao divide fica no bau.
- **Dar XP...** (mestre): ja comeca com a XP dos monstros no mapa; dividir entre os escolhidos ou o mesmo valor pra
  cada um. Soma na ficha, avisa no chat quem ja pode subir de nivel (tabela de XP do D&D 5e) e anota em Campanha >
  Jogadores (pelo nome do personagem). Sem grupo montado, vale pras fichas dos tokens de jogador no mapa.
- **Subir por marco**: avisa a todos que o grupo sobe de nivel (pra quem joga sem XP).

### Anotacoes dos jogadores (Diario)

Cada um escreve as proprias anotacoes da campanha. "So eu" fica no computador de quem escreveu; **compartilhada**
aparece no Diario de todo mundo (no navegador tambem), com o nome de quem escreveu, e de quem entrar depois. So quem
escreveu (ou o mestre) muda ou apaga. O mestre guarda as compartilhadas e manda de novo na proxima sessao.

### Descanso do grupo

Combate > Mestre > **Descanso curto** / **Descanso longo**: abre a lista de quem descansa (as fichas dos tokens no mapa
e as do grupo, todas marcadas; desmarque quem fica de vigia). Curto: gasta dados de vida enquanto falta PV e recupera
os recursos de descanso curto. Longo: PV, dados de vida, espacos de magia, recursos e -1 de exaustao. O chat mostra o
que cada um recuperou ("Lyra: +14 PV, 1 dado de vida, 3 espacos de magia, Rage").

### Reacoes no combate

Cada cartao da fila de turnos mostra se a **reacao** esta livre ou usada (monstros em grupo: "Reacoes: 2/3"). Quem
controla o token clica pra marcar ou devolver; tambem da no menu do token na iniciativa. Ela **volta sozinha no comeco do
turno** da criatura, e todas voltam quando um combate comeca ou termina. Todo mundo ve, e o chat avisa quem usou (token
oculto: so o mestre). No navegador fica em **Combate**. Na mesa online, cada jogador so muda a dos proprios tokens (o
servidor confere), e o mestre muda qualquer uma.

### Relogio do turno

Combate > icone do relogio (mestre): quanto tempo cada um tem pra jogar (30 s a 5 min, ou outro). Aparece na fila de
turnos sobre o mapa e no painel de combate, pra todos (no navegador tambem); fica amarelo nos ultimos 10 segundos e
vermelho quando acaba. **So avisa** (no chat do mestre e de quem esta na vez): ninguem perde o turno sozinho. Recomeca
a cada turno; o mestre pausa clicando no relogio da fila, e no menu tem "Reiniciar o tempo deste turno".

### Mandar material pros jogadores (Diario)

- **Mandar imagem pra...**: escolhe a imagem (bilhete, mapa do tesouro, retrato), pra quem vai e ela ja abre numa
  janela na tela deles. Fica guardada no Diario de cada um.
- Toda anotacao do Diario tem **Pra quem**: todos os jogadores ou so alguns (quem esta conectado). Quem nao esta na
  lista nem recebe; tirar alguem da lista tira a anotacao dele. Na lista do mestre aparece "→ Ana, Beto".
- **Abrir na tela deles**: revela a escolhida (se precisar) e abre na tela de quem recebe. No navegador, abre a aba
  Diario nela.

### Musicas em sequencia

Som > **Tocar em sequencia**: toca as musicas escolhidas (Ctrl+clique pra escolher varias; nenhuma ou uma = a
biblioteca toda) uma atras da outra, pra todos; **Aleatorio** embaralha. Acabou a lista, recomeca. "Parar musica"
encerra a lista.

### Nomes do jogo em ingles

Nomes de magias, feats e features de classe ficam no original em ingles (Rage, Bardic Inspiration, Channel Divinity,
Fireball, Bless...), no programa, no PDF e na pagina do site. Fichas antigas com os recursos em portugues ("Furia")
viram o nome oficial sozinhas ao aplicar a classe, sem perder os usos gastos.

### Reconectar sozinho

Se a internet de alguem pisca, o programa (e a pagina do navegador) tenta voltar sozinho por uns 2 minutos, com o
aviso "Conexao caiu. Reconectando..." no meio do mapa. Voltando, a mesa chega de novo (posse dos tokens mantida pelo
id do jogador). Sair de proposito ("Desconectar") nao tenta voltar. Quem hospeda nao reconecta (a mesa e dele).

### Area da magia presa no cursor

Ao conjurar uma magia de area com dados (pela ficha ou pela barra de acoes), a forma certa aparece no mapa presa no
cursor: esfera/raio e cubo seguem o mouse; cone e linha saem do token do conjurador na direcao do mouse. **Clique**
marca a area: quem esta dentro vira alvo e os dados/salvaguardas seguem como antes. **Esc ou botao direito** conjura
sem area (usa os alvos marcados). A area vem do texto da magia ("Self (15-foot cone)", "20-foot-radius Sphere",
"cone de 4,5 m"); fichas antigas buscam a magia com o mesmo nome no compendio.

### Navegador dos jogadores atualizado

A pagina do navegador agora acompanha o programa: segue a **camera guiada** pelo mestre e o **"olhem aqui"**, mostra
as **zonas visiveis** (terreno dificil) e a regua conta o terreno em dobro, tem a **barra de acoes** (toque no seu
token: ataques e magias da ficha, sem sair do mapa) e a **visao nova** (penumbra, visao no escuro, luzes fixas do mapa,
visao verdadeira/as cegas).

### Desfazer dano

Depois de "Dano nos alvos", "Metade" ou "Curar" no cartao de uma rolagem, aparece no chat (so na sua tela) a linha
"Dano aplicado: Goblin 12 → 4 PV" com o botao **Desfazer**, que volta os PV de antes. Ctrl+Z tambem desfaz. Vale pros
tokens que voce mesmo mexeu (o pedido que vai pro mestre, o mestre e quem desfaz).

### Criador de personagem (D&D 5e)

**Fichas > icone da faisca ("Criar personagem passo a passo...")**: escolha classe (niveis 1 a 20) e subclasse,
antecedente e especie, atributos (valores prontos, compra de 27 pontos ou digitar o que rolou), pericias, equipamento e
magias. No fim ele mostra o resumo e cria a ficha com PV, CA, ataques, itens, dinheiro, caracteristicas e espacos de magia.

- **Nao inventa escolha**: o que depende do jogador (linhagem, talento, Fighting Style, idiomas...) fica na lista
  **"Falta fazer (criador de personagem)"**, salva nas caracteristicas da ficha (apague quando terminar).
- Nas classes de 2024 que estao no SRD, ele sabe o equipamento, quantas magias e quais. "Mostrar de todas as classes"
  libera magias de outros livros, e a lista pede pra conferir. Nas outras classes, o equipamento e os espacos de magia
  ficam pra preencher seguindo o livro.
- Compendio da mesa sem especies, antecedentes, magias ou itens: ele usa o conteudo do programa, sem mudar a mesa.
- PV dos niveis seguintes pela media. A ficha em branco continua em "Nova ficha...".

Os dados ficam em `resources/srd/criacao.json` (so SRD 5.2.1, gerado e conferido com o PDF oficial). As regras estao no
`CharacterBuilder` (sem tela) e a janela no `CharacterBuilderView`.

### Historico das fichas

O programa guarda sozinho as versoes antigas de cada ficha (pasta `historico-fichas` da mesa): no maximo uma a cada 5
minutos, mais a primeira de cada vez que o programa abre e a de quando some muita coisa de uma vez. Ficam as 20 mais
novas e a ultima de cada um dos ultimos 30 dias.

- **Fichas > botao direito na ficha > "Versoes anteriores..."**: mostra o que muda (nivel, PV, atributos,
  caracteristicas, magias, itens...) e volta pra versao escolhida. A de agora tambem fica guardada. O nome, o dono e se
  ela esta escondida nao mudam. Na mesa online, so o dono e o mestre podem.
- **Fichas > Mais > "Recuperar ficha apagada..."**: a ficha volta como estava, ainda ligada aos tokens dela.
- Ficha que o mestre **esconde** some do computador dos outros jogadores com o historico junto.
- O historico vai no backup completo (exportar mesa), mas nao no automatico.

### Cofre de personagens (levar a ficha pra qualquer mesa)

Suas fichas guardadas no seu computador, fora das mesas: **Fichas > Mais > "Guardar ficha aberta no meu cofre"** (ou
botao direito na ficha > Guardar no meu cofre). Em outra mesa, ate de outro mestre: **Fichas > Mais > "Trazer do meu
cofre..."**. O retrato e as imagens do modelo de PDF vao junto. Online, a ficha trazida chega como sua. Depois de
guardada, cada vez que a ficha e salva o cofre acompanha (o personagem evolui junto). Fica em
`~/.vttcaseiro/cofre`.

### Baralhos de cartas

Mundo > Diario > **Baralhos** (so o mestre). O **+** cria: baralho comum (52 + 2 coringas), taro (22 arcanos
maiores), de imagens (uma carta por imagem) ou de texto (uma carta por linha; "Nome: texto"). **Comprar** mostra a
carta a todos no chat (com a imagem); **So pra mim** so o mestre ve; **Dar a um jogador...** manda so pra ele. A
carta sai do monte ate **Embaralhar** (que junta todas de volta).

### Ver o mapa como um jogador

Mestre: clique na bolinha do jogador > **"Ver o mapa como ..."**, ou botao direito no token > ... > **"Ver o mapa como
..."**. O mapa fica como aquele jogador ve: escuro e visao de verdade, neblina opaca e sem os tokens ocultos. Um aviso
no alto tem o botao **"Voltar a visao do mestre"** (trocar de cena tambem volta).

### Atalhos do teclado

Engrenagem > **Atalhos do teclado...** (ou F1 > "Mudar atalhos..."): clique na tecla de uma acao e aperte a nova.
Da pra trocar as ferramentas (1 a 9), desligar ferramenta, mirar, girar, esconder e a ajuda. Esc, setas e Delete
sao fixos. Se a tecla ja era de outra acao, a outra fica sem tecla. "Voltar ao padrao" desfaz tudo.

### Zonas no mapa

Barra do mapa > **Paredes > Zona** (so o mestre): arraste um retangulo e escolha o tipo. Com a ferramenta ligada,
clique numa zona pra editar (botao direito: apagar).

- **Armadilha**: quando um token entra, o mestre recebe o aviso com a salvaguarda (atributo, CD, dano e tipo) e o
  botao **"Rolar salvaguarda"**, que rola e ja aplica o dano (metade se passar, se marcado). Pode disparar uma vez so
  (depois fica desarmada; "Armar de novo" na janela da zona).
- **Portal / escada**: o jogador dono do token vai sozinho pra cena de destino (grupo dividido), e o token vai junto.
  Ele aparece logo fora do portal que volta pra cena de onde veio (se tiver um la).
- **Area de dano**: quem comeca o turno dentro (lava, fogo, acido) leva o dano e aparece no chat.
- **Terreno dificil**: a regua de movimento conta cada casa dentro em dobro. Nasce visivel pros jogadores.
- **Aviso**: um texto pro mestre quando alguem entra (e, se marcado, pro jogador por sussurro).
- **Som**: quando alguem entra, toca pra todos um som da aba Som: um efeito (uma vez), troca a musica ou troca o
  ambiente (em loop). "(parar o que esta tocando)" para a musica/ambiente. Com "So com token de jogador" (ligado por
  padrao), monstro andando nao dispara. Bom pra taverna, caverna, chuva la fora.

So o mestre ve as zonas; o servidor nem manda as escondidas pros jogadores. O aviso chega pro mestre mesmo que ele
esteja olhando outra cena. Jogando sozinho (sem conexao), o proprio programa confere as zonas quando o token e
arrastado.

### Esconder o que o mestre preparou

- **Fichas**: botao direito na lista > "Esconder dos jogadores". So o mestre (e o dono, se tiver) recebe.
- **Ja nascer escondida**: ao criar ficha ou monstro/PdM, o mestre marca "Esconder dos jogadores (só o mestre vê)" na janela do modelo. O programa lembra a ultima escolha (monstro comeca marcado, ficha desmarcada).
  Se o jogador ja tinha recebido, a ficha some da lista dele.
- **Monstros**: nascem escondidos (o jogador nao ve nem que o monstro existe); botao direito > "Mostrar
  a ficha aos jogadores" libera.
- **Cenas**: o jogador nunca recebe a lista de cenas, so a cena aberta. "Abrir escondida (preparar)"
  deixa ele so com o aviso "o mestre esta preparando a cena" ate voce mostrar.

### Pins: pontos de informacao que abrem outros mapas

Barra do mapa > **Pins** > **"Colocar pin"** e clique no mapa (so o mestre cria).
Cada pin tem nome, tipo (cidade, capital, vila, loja, taverna, templo, masmorra,
perigo, tesouro, informacao), um texto e, se quiser, **uma cena ligada**:

- Clicar no pin abre um cartao com o texto. Pin ligado a uma cena mostra
  **"Abrir mapa: ..."**: o mestre clica e a mesa toda vai pra la. Um botao
  **"Voltar para ..."** aparece no canto pra voltar ao mapa anterior (pais ->
  cidade -> loja e volta).
- Na janela do pin, **"Nova cena com imagem..."** cria a cena do lugar e ja liga;
  **"Gerar no Watabou"** abre o gerador de cidade/vila/masmorra com aquele nome
  (exporte o PNG la e use "Nova cena com imagem...").
- **Oculto**: so o mestre ve; o servidor nem manda pros jogadores. "Mostrar aos
  jogadores" no cartao revela.
- Arrastar move (mestre); botao direito edita/apaga. Jogador ve os pins (tambem
  pelo navegador), le o cartao e pode clicar **"Pedir pra ir"** (sussurro pro mestre).
- Importando o Azgaar com o JSON, as capitais e maiores cidades ja viram pins (com
  reino, populacao e o link do gerador de cidade). Na masmorra do Watabou, cada nota
  numerada vira um pin oculto em cima do numero.

**Pelo terminal** (qualquer sistema), com um JDK 25+ no `JAVA_HOME`:

```
cd vtt-client
mvnw.cmd javafx:run      (Windows)
./mvnw javafx:run        (Linux/Mac)
```

ou `mvn javafx:run` se tiver o Maven instalado. `mvnw.cmd test` roda os
testes (~1070 execucoes, contando repeticoes).

**Se nao achar JDK**: instale um JDK 25+ (ex.: adoptium.net) ou, no
IntelliJ, *File > Project Structure > SDK > Download JDK* (versao 25+).

Todos na mesa precisam da MESMA versao do programa (protocolo de rede 3).

Testado nesta maquina: JDK 27 + JavaFX 27.0.1 + Maven 3.9.9 -- `rodar.cmd`
sem `JAVA_HOME` e sem Maven instalado abre o programa e passa os testes.

### Abrindo no IntelliJ

Isto e um projeto Maven padrao (tem `pom.xml` na raiz) -- nao precisa de
nenhum passo especial:

1. **File > Open...** e escolha a pasta raiz do projeto (a que tem o
   `pom.xml`, `src/`, este `README.md` etc. dentro -- a pasta que voce
   extraiu do zip). O IntelliJ detecta o `pom.xml` automaticamente e
   oferece "Open as Project" (ou simplesmente abre direto, dependendo da
   versao).
2. Deixe o IntelliJ importar as dependencias do Maven (ele baixa o
   `javafx-controls`/`javafx-base`/`javafx-graphics` 27.0.1 de verdade do
   Maven Central na primeira vez -- sua maquina tem internet normal,
   diferente deste sandbox). Acompanhe a barra de progresso no canto
   inferior direito ("Importing Maven project...").
3. Confira o **Project SDK**: `File > Project Structure > Project` --
   voce ja confirmou que o JDK 27.0.1 esta selecionado ali, entao esta
   parte ja esta pronta.
4. Pra rodar: abra a aba **Maven** (geralmente uma aba lateral vertical
   escrita "Maven") > `vtt-client` > `Plugins` > `javafx` > de duplo
   clique em `javafx:run`. Isso compila e abre a janela do programa.
   Alternativa: `Run > Edit Configurations... > +  > Maven`, com
   "Command line" = `javafx:run`, e depois rodar essa configuracao
   sempre que quiser (fica salva, nao precisa cavar o menu Maven de novo).

Se der erro de "release version X not supported" ou parecido ao compilar,
confira se o `maven.compiler.release` do `pom.xml` (hoje em `25`) bate com
o JDK que o IntelliJ esta usando pra esse projeto -- isso costuma ser
"Project SDK" errado, nao um problema do codigo.

## Importador de classes do 5etools

Painel **Fichas** > **"Abrir compêndio..."** > "Importar classes (class-\*.json)...". Le o formato
de verdade do 5etools e monta classe + subclasses + features por nivel --
logica portada direto do `ClassService` do projeto `customizr` da sua
noiva (Spring Boot), adaptada pra Gson/arquivo. Ver `HANDOFF.md` pro que
foi testado (a logica de casamento/deteccao, 24 casos) e o que nao foi
(a leitura do JSON em si).

## Inventario, Party e Feats

Inspirado em padroes do projeto `customizr` (Spring Boot) da sua noiva:
sistema de moedas/inventario de verdade (`com.vttcaseiro.inventory`),
compartilhado pela Party (`com.vttcaseiro.party.Party`) e individual por
ficha, e Feats com pre-requisito polimorfico de verdade
(`com.vttcaseiro.character.prerequisite`). Tudo testado de verdade exceto
a peça que ensina o Gson a salvar a lista de pre-requisitos (ver
`HANDOFF.md`). **Agora tem aba "Party"**: nome (editavel), membros
(adicionar a ficha aberta / remover selecionado), inventario
compartilhado (adicionar item, transferir 1 unidade pra ficha aberta) --
sincroniza pela rede com todo mundo conectado. Transferir pra uma ficha
que nao seja a ultima aberta e editar dinheiro da Party ainda nao tem
botao (ver `HANDOFF.md`).

## Backend reestruturado

`Main.java` nao mexe mais direto em `SceneModel`, `GameClient`/
`GameServer` ou `LibraryStorage`. Isso tudo mora em `com.vttcaseiro.service`
(MesaService, SceneService, CharacterService, NetworkService), que falam
com uma interface de armazenamento (`com.vttcaseiro.repository.MesaRepository`)
em vez de uma classe concreta. A rede ganhou heartbeat (detecta queda de
conexao de verdade) e validacao de dono de token/mestre no servidor. Ver
`HANDOFF.md` pra detalhes e pro que foi testado.

## IMPORTANTE: compila de verdade, mas nunca rodou com tela nenhuma

Esse ambiente tem `javac` e um `.jar` do Gson de verdade, mas **nao tem
acesso a internet pra baixar o JavaFX** (nem pelo Maven Central nem por
nenhum espelho -- ja testei um monte, e e bloqueio de rede da sessao,
nao falta de esforco). Pra nao deixar os 9 arquivos que usam JavaFX
(`Main.java`, `ImageCodec.java`, `NetworkService.java`, os 6 de `view/`)
so "revisados a mao" pra sempre, escrevi uma biblioteca de **stubs**
do JavaFX (classes fajutas com os mesmos nomes/metodos da API real, sem
nenhuma implementacao por dentro) e compilei o projeto INTEIRO contra
ela com o `javac` real. Resultado: **os 82 arquivos .java de
`src/main/java` compilam sem erro nenhum, pela primeira vez.** Isso
pega erro de tipo/metodo/assinatura em tudo, incluindo a tela -- mas
**NAO prova que a tela renderiza, que o layout fica bonito ou que um
clique de fato dispara o que deveria**, porque nenhum JavaFX real rodou
aqui ainda. A camada de rede (sockets) e `AppSettings` continuam sendo
a excecao testada de verdade (com testes equivalentes num `java` puro,
sem precisar de tela). Ver `HANDOFF.md`, secao "Verificacao desta
rodada: os 82 arquivos .java do projeto compilam de verdade agora",
pra entender exatamente o que isso prova e o que nao prova.

## Primeira vez abrindo

1. O programa pede a pasta onde ficam suas mesas (ele lembra depois disso,
   nao pergunta de novo nas proximas vezes).
2. Escolha "+ Nova mesa..." e de um nome (ex.: o nome da campanha).
3. Isso abre a janela principal, ja dentro dessa mesa.

## O que tem

- **Mesas**: cada mesa e uma pasta de verdade (com `mapas/` e `fichas/`
  dentro). Trocar de pasta de mesas, criar mesa nova, reabrir uma mesa
  existente -- tudo na tela inicial.
- **Cenas (mapas)**: aba "Mapa" mostra a lista de cenas da mesa atual.
  "+ Nova cena..." pede uma imagem (PNG/JPG/WEBP -- funciona com mapas
  exportados do Azgaar's Fantasy Map Generator ou do Watabou City
  Generator) e um nome, salva na mesa e ja troca pra ela. Clique duplo
  na lista abre outra cena salva. "Salvar cena atual na mesa" grava
  qualquer mudanca (tokens, grade) de volta.
- **Grade**: desenhada por cima do mapa (70px por celula por padrao).
  Campo "Grade" + "Aplicar" muda o tamanho a qualquer momento. Campo
  "Pes por celula" (5 por padrao, a regra padrao do 5e) alimenta a regua
  de medicao e os templates de area abaixo.
- **Regua de medicao**: botao "Medir" na barra flutuante -- clicar-e-
  arrastar no mapa vazio desenha uma linha e mostra a distancia em pes
  (regra de movimento do 5e de verdade: diagonal custa o mesmo que
  ortogonal, nao a hipotenusa de Pitagoras).
- **Rastreador de iniciativa**: aba "Iniciativa", lista os tokens da cena
  ordenados por iniciativa (maior primeiro). "Rolar iniciativa pra todos
  (1d20)", clique duplo pra editar a mao (ex.: somar modificador),
  "Proximo turno"/"Reiniciar rodada" com destaque de quem esta na vez.
  Local desta janela, nao sincroniza pela rede (ver `HANDOFF.md`).
- **Imagens das condicoes e marcadores**: na janela de Condicoes, **"Importar imagens"** le um pacote seu (pasta ou
  .zip com PNGs: `Blind.png`, `Poisoned.png`, `Flying.png`...). As 15 condicoes oficiais ganham a imagem, e as
  outras viram **marcadores** que so aparecem no token e nao mudam regra nenhuma. O programa nao traz nenhuma: elas
  ficam em `<pasta do usuario>\.vttcaseiro\condicoes` e, quando o mestre abre a mesa, vao pros jogadores dele
  (programa e navegador). **Nao coloque pacotes sem licenca no repositorio.** Sem imagem, vale a bolinha com letras.
- **Trocar imagens**: token (botao direito > "Trocar imagem..."), objeto e efeito (em Editar objetos, botao direito >
  "Trocar imagem...") e **mapa** (botao direito na cena atual, ou Configurar cena). O lugar, o tamanho e o giro
  continuam; no mapa, tokens, paredes, pins e o resto ficam no mesmo lugar do desenho. Ctrl+Z desfaz.
- **Tamanho do mapa e grade**: ao mudar o tamanho, tudo acompanha o desenho (tokens, paredes, luzes, pins, objetos,
  zonas, desenhos e, na grade quadrada, a neblina). A mudanca, inclusive dos pes por casa, vai pra todos, e ninguem
  perde o zoom nem a posicao.
- **Travar pins**: botao direito no pin (ou no cartao dele) > Travar. Travado, ele nao arrasta nem e apagado sem
  querer. No botao de ajustes dos pins da pra travar ou destravar todos da cena.
- **Alvo**: Ctrl+clique mira num token, e o alvo anterior sai. **Ctrl+Shift+clique** mira em mais de um; a tecla T
  mira na selecao inteira.
- **Condicoes no token**: botao direito num token abre um seletor com as
  15 condicoes do 5e (Envenenado, Atordoado, Caido...); cada uma marcada
  aparece como um selinho colorido em cima do token. Local, nao
  sincroniza pela rede.
- **Templates de area de efeito**: botao "Area (template)" + seletor de
  forma (Circulo/Cone/Linha/Cubo) na barra flutuante -- clicar-e-arrastar
  desenha a area e mostra o tamanho em pes; "Limpar area" apaga. Local,
  nao sincroniza pela rede.
- **Zoom**: roda do mouse, **centrado no cursor** (o ponto do mapa sob o
  mouse continua sob o mouse depois do zoom, nao "escorrega"). **Navegar**:
  arrastar com o botao direito. **Centralizar**: botao na barra de
  ferramentas flutuante sobre o mapa, reseta zoom/posicao.
- **Tokens**: "+ Token" (na barra flutuante sobre o mapa) pede um nome e
  oferece escolher uma imagem -- cancelar o seletor de imagem cria o
  token mesmo assim, com uma silhueta padrao no lugar. "+ Token (galeria)"
  faz a mesma coisa escolhendo de uma imagem JA usada antes nesta mesa
  (ver "Galeria de imagens" abaixo), sem reabrir o seletor de arquivo.
  Arraste com o botao esquerdo pra mover (encaixa na grade ao soltar);
  passar o mouse por cima destaca o token; duplo-clique edita o PV (e
  aparece uma barrinha colorida de vida acima do token quando o PV esta
  definido).
- **Fichas**: aba "Fichas" mostra a lista de fichas da mesa atual.
  "+ Nova ficha..." pede SO o nome (sem forcar escolher imagem nenhuma --
  a ficha nasce com uma silhueta generica) e abre numa janela propria com
  atributos, PV/CA e uma lista de tracos/feats clicavel (manda pro chat).
  Clicar no retrato troca a imagem depois, se quiser, ou use o botao
  "Galeria" ao lado pra reusar uma imagem ja guardada nesta mesa;
  arrastar o retrato pro mapa cria um token vinculado aquela ficha. A
  janela da ficha tambem tem **slots de magia** (por nivel, com "Usar"/
  "Descanso longo" e um botao pra configurar o maximo de cada nivel) e
  **personalidade** (idade/altura/olhos/pele/cabelo/alinhamento/tracos/
  ideais/vinculos/defeitos/historia, tudo opcional e editavel numa janela
  propria).
- **Chat/Dados unificados**: um campo so, sempre visivel embaixo da tela.
  Mensagem normal, ou `/r 2d6+3` (ou `/roll 1d20+5`) pra rolar. Botoes
  rapidos: d20, d100, Vantagem, Desvantagem (sincronizam pela rede quando
  conectado). Cada linha do chat tem uma cor pelo tipo (rolagem, chat,
  erro, sistema).
- **Rede**: painel "Rede". "Hospedar aqui" sobe um servidor nesta maquina
  (a cena atual vira o ponto de partida compartilhado) e ja conecta nele;
  "Entrar numa mesa online" (tela inicial ou painel Rede) entra no servidor de outra pessoa.
  Conectado, mover token / adicionar token / rolar dado (incluindo
  vantagem/desvantagem) passam a valer pra todo mundo. **Imagens de token
  e de mapa viajam pela rede de verdade agora** (nao so o caminho do
  arquivo -- isso fazia a imagem sumir pra quem nao era o dono do
  arquivo). Mostra a lista de quem esta conectado agora, atualizada
  sozinha. So o mestre (quem hospedou) e quem criou um token controla
  ele; conexao caindo avisa na tela em vez de ficar em silencio. Ver
  `HANDOFF.md` pra saber exatamente o que foi testado de verdade aqui.
- **Testes**: `mvn test` roda os testes de `DiceRoller`, `NetMessage`,
  `NetCodec` e `LibraryStorage` (`src/test/java`).

## Fichas de monstro e CR

`MobSheet` e uma ficha de monstro/NPC, construida em cima do mesmo
vocabulario de `CharacterSheet` (tamanho, tipo de criatura, alinhamento,
resistencias/imunidades a dano, sentidos, idiomas, acoes/acoes
legendarias clicaveis). `ChallengeRatingCalculator` sugere o CR de um
monstro caseiro a partir de PV/CA/dano/ataque, seguindo o algoritmo do
Dungeon Master's Guide. Guardado em `mobs/` dentro da mesa, do mesmo
jeito que uma ficha de jogador fica em `fichas/`. **Importador do
bestiario do 5e.tools pronto**: aba "Fichas", botao "Importar monstros
(bestiary-\*.json)..." -- importa um `bestiary-*.json` inteiro de uma
vez (testado com os 503 monstros do Manual dos Monstros 2024 de
verdade); `bestiario-seed/bestiary-xmm.json` ja vem com esse arquivo
pronto. **Agora tem tela tambem**: clique duplo num monstro da lista
abre a ficha (`MobSheetView`), com os mesmos tracos/acoes/acoes
legendarias clicaveis pro chat que a ficha de jogador tem. Percepcao
passiva e bloco de conjuracao estruturado continuam de fora (ver
`HANDOFF.md`).

## Galeria de imagens: deduplicado por hash + reutilizavel

`ImageAssetStore` guarda cada imagem UMA VEZ por conteudo (hash SHA-256)
em `assets/images/` dentro da mesa -- 10 tokens com o mesmo retrato nao
guardam 10 copias da mesma imagem. `imageAssetId` em `TokenModel`/
`CharacterSheet`/`MobSheet` referencia esse id. **Agora tem tela
tambem** (`ImageGalleryView`): escolher uma imagem num token novo
("+ Token (galeria)") ou no retrato de uma ficha (botao "Galeria")
sem reabrir o seletor de arquivo -- toda imagem escolhida pelo seletor
de arquivo normal tambem entra na galeria automaticamente, pra poder
ser reusada depois. `MobSheetView` ainda nao usa a galeria pro retrato
do monstro (so `TokenNode`/`CharacterSheetView` foram migrados). Sem
"apagar imagem da mesa" ainda. Ver `HANDOFF.md`.

## Compendio e anexos na ficha

Classes, antecedentes, especies, feats, itens e magias agora podem
viver num "compendio" por mesa (`compendio.json`), e uma ficha pode
ANEXAR uma entrada dele (so a referencia -- corrigir a entrada depois
atualiza em toda ficha que a anexou). **Os 5 importadores de
antecedente/especie/feat/item/magia do 5e.tools estao prontos** (texto
convertido de JSON cru pra legivel, antecedente ligado ao feat que
concede, especie ligada a magia que concede) -- ver
`compendio-seed/LEIA-ISTO.md` pra um compendio JA PRONTO com o
conteudo do Jogador e do Mestre 2024 (XPHB/XDMG), pra copiar direto
pra sua mesa. **Agora tem tela tambem**: aba "Fichas" tem um botao de
importar pra cada um dos 5 tipos (abre o arquivo `.json` do 5e.tools),
e uma caixa de busca + "Anexar na ficha aberta" pra ligar uma entrada
do compendio numa ficha sem editar JSON na mao. Na janela da ficha,
os anexos aparecem numa segunda lista (abaixo dos tracos), clicavel
igual aos tracos -- clicar manda o texto atual da entrada pro chat.
Ver `HANDOFF.md` pra detalhes de cada importador.

## Rede: ficha/monstro/party/mapa sincronizam agora

Alem de token/dado/chat, a rede agora sincroniza ficha de personagem,
ficha de monstro, a Party (com o inventario compartilhado) e troca de
mapa/cena entre todos os conectados -- incluindo quem entra DEPOIS de
algo ja ter sido sincronizado. Ver `HANDOFF.md`.

## Baixar do 5etools (só na versão completa)

Fichas > **"Abrir compêndio..."** > **"Baixar do 5etools (escolher os livros oficiais)..."**. Baixa o zip do espelho do
código do 5etools no GitHub (`5etools-mirror-3/5etools-src`, uns 50 MB; guardado em `~/.vttcaseiro/5etools/` pra escolher
outros livros sem baixar de novo) ou usa uma pasta `data` do 5etools que você já tenha. Aí você marca os livros e o
programa monta o conteúdo pronto em `~/.vttcaseiro/conteudo-5etools/` (`compendio.json`, `bestiario.json` e
`classes/`, o mesmo formato do que vem dentro da versão completa) e já carrega na mesa aberta. Nas outras mesas, use
"Carregar conteúdo pronto".

- **Só oficiais:** os livros e aventuras da lista do próprio 5etools (`books.json` e `adventures.json`: Wizards e
  parceiros do D&D Beyond), sem Unearthed Arcana nem World of Warcraft. Começam marcados os de 2024 (XPHB, XDMG, XMM).
- **Cópias montadas:** muita entrada do 5etools é uma cópia (`_copy`) de outra com mudanças (monstros, itens, as
  subclasses de 2014 nas classes de 2024). `fivetools/FiveToolsCopies` monta elas inteiras antes dos importadores, a
  mesma lógica do servidor do site. Com o zip de 01/12: 2024 = 391 magias, 811 itens, 520 monstros e 48 subclasses;
  todos os oficiais = 969 magias, 2739 itens, 4419 monstros e 324 subclasses, nenhum monstro sem PV e nenhuma subclasse
  sem habilidade (`FiveToolsRealZipTest`, roda com `-Dvtt.5etools.zip=caminho`).
- **Nada some:** a pasta nova só troca a anterior no fim; se algo der errado, a anterior fica. Na mesa, o que já existe
  não é trocado. "Voltar ao conteúdo que veio com o programa" apaga a pasta montada.
- **Fora da versão pública:** o pacote `com.vttcaseiro.fivetools` não é compilado no perfil `publico` (pom.xml), e o
  `criar-instalador.cmd /publico` apaga o compilado antigo e para se achar o pacote dentro do programa. O `Main` acha a
  janela pelo nome; sem ela, o botão não aparece.

## Imagens dos monstros do 5etools (por link)

Botão direito num monstro (Fichas > Monstros e PdMs): **"Imagem do 5etools (por link)..."** baixa o token (ou a
ilustração inteira) daquele monstro e põe como retrato dele; os tokens dele na cena trocam junto. **"Imagens do
5etools pra todos sem imagem..."** faz isso pra todos os monstros que sabem de que livro vieram (os importados do
bestiário a partir desta versão guardam o livro, ex.: XMM). As imagens são baixadas só neste computador e nunca vão
pro repositório. O 5etools serve em `.webp`; o programa converte pra PNG. Se o site mudar de endereço, a preferência
`5etools.imagens` troca a base (padrão `https://5e.tools/img`).

## Créditos (SRD 5.2.1)

This work includes material from the System Reference Document 5.2.1 ("SRD 5.2.1") by Wizards of the Coast LLC, available at https://www.dndbeyond.com/srd. The SRD 5.2.1 is licensed under the Creative Commons Attribution 4.0 International License, available at https://creativecommons.org/licenses/by/4.0/legalcode.

Mudanças feitas no material do SRD: os textos foram separados e organizados no formato do Customizr, alguns rótulos aparecem traduzidos na tela (por exemplo, "CD" no lugar de "DC"), e algumas listas e tabelas foram reorganizadas. Em habilidades que se repetem, há uma indicação curta do nível onde está o texto. No fim de Telekinesis, que termina numa vírgula no documento, foi colocado um ponto.

Compatível com a quinta edição (5E compatible).

## Instalador (pra mandar pros jogadores)

`criar-instalador.cmd` (dois cliques) gera `mesa-pc\instalador\completo-nao-publicar\Customizr-1.0.N.exe` (~65 MB, com o Java embutido).
Quem recebe dá dois cliques e "Avançar":

- instala na pasta do usuário (`%LOCALAPPDATA%\Customizr`), **sem pedir senha de administrador**;
- cria atalho no menu Iniciar (pasta Customizr) e, se a pessoa marcar, na área de trabalho;
- aparece em "Adicionar ou remover programas";
- **versão nova entra no lugar** da antiga (N cresce a cada mudança do programa);
- desinstalar tira o programa e os atalhos, mas não os registros (`.vttcaseiro`) nem as mesas **que estão fora da
  pasta do programa**.

**NUNCA guarde uma mesa (nem outro arquivo) dentro da pasta do Customizr.** Desinstalar ou trocar de versão **apaga a
pasta inteira**, com tudo que estiver nela (é assim que o instalador do jpackage funciona). O programa avisa ao abrir uma
mesa que está lá dentro, e o "Atualizar" não começa enquanto houver algo que não é dele na pasta. O instalador aberto à
mão não tem essa trava: confira antes.

**Instalado fora do C:**, trocar ou desinstalar à mão pode mostrar o erro 1926 (`Config.Msi`), um para cada arquivo
antigo. Ele vem da limpeza do próprio Windows, depois que a versão antiga já saiu: clique em **OK em todos e não
cancele**. Se cancelar ou falhar ali, o programa pode sumir; abra o instalador de novo. Não apague a pasta `Config.Msi`
nem mude as permissões dela. O botão "Atualizar" não mostra essas janelas.

**Por que o instalador continua com o modelo padrão do jpackage** (testado em 01/12/2026 com um programa de mentira):
tirar a antiga *depois* de pôr a nova apagaria a nova (a antiga apaga a pasta inteira ao sair), e tirar *dentro da mesma
operação* perde o registro da antiga quando a nova falha, deixando as duas registradas depois. A proteção fica no
atualizador.

Precisa do JDK 25+ e do **WiX Toolset 3.14** (o script procura em `D:\tools\wix314`, na instalação padrão ou no
PATH). O `criar-launcher.cmd` continua existindo pra quem só quer a pasta com o `Customizr.exe`.

O Windows pode mostrar "aplicativo não reconhecido" na primeira vez (o instalador não tem assinatura digital, que é
paga): "Mais informações" > "Executar assim mesmo".

## Registros de erro

Ficam em `<pasta do usuário>\.vttcaseiro\registros`, e **nada é gravado por cima**:

- **`sessao-data_hora-....log`**: um arquivo novo cada vez que o programa abre, com o que aconteceu, inclusive os
  avisos de erro que apareceram na tela;
- **`erro-data_hora.txt`**: um arquivo novo para cada erro inesperado ou conexão que falhou, com a versão, o caminho
  completo do erro e as últimas 150 linhas antes dele. É esse que vale mandar.

Ficam guardados os arquivos das últimas sessões e os 300 erros mais novos (no máximo 50 por sessão, para um erro
repetido não encher o disco). Os `customizr-N.log` das versões antigas não são apagados. Quando acontece um erro
inesperado, a mesa continua aberta e o botão **"Abrir pasta de registros"** leva até lá; ele também fica nas
configurações da mesa (engrenagem).

## Atualizar por dentro do programa

O programa sabe a própria versão (`versao.txt`, gravado ao montar: commit, data e número 1.0.N). Ao abrir, pergunta
ao GitHub, no máximo a cada 6 horas, qual é o último instalador publicado; é só leitura, e nada seu vai junto. Se
houver um mais novo, aparece o botão **"Atualizar"** no alto, com o que mudou. **"Baixar e instalar"**:

1. baixa o instalador (com a porcentagem; dá pra cancelar), só das Releases do repositório do Customizr, por https;
2. confere o tamanho e o **SHA-256** publicados; se algo não bater, o arquivo é apagado e nada muda;
3. confere se há algo que não é do programa na pasta dele (se houver, não começa e diz o que é);
4. salva tudo como ao fechar (cena, fichas, Campanha), fecha e **guarda uma cópia do programa** em
   `.vttcaseiro\atualizacao\antes` (se não der, nada muda);
5. instala **na mesma pasta onde ele já está** e abre de novo. Se o programa sumir no meio, tenta mais uma vez; se ainda
   assim não der, **devolve a cópia** e abre o de antes. O que aconteceu fica em `atualizacao\atualizar.log`. Quando a
   cópia é devolvida, o Customizr abre normalmente, mas pode não aparecer em "Adicionar ou remover programas" até a
   próxima instalação, e alguns arquivos antigos sem uso podem continuar na pasta.

Essa proteção vem do programa que **já está instalado**: só vale ao sair de uma versão que já tem ela.

As mesas fora da pasta do programa, as fichas e as preferências continuam. Numa mesa online, ele avisa antes que atualizar desconecta. O SHA-256 garante
que o arquivo é o publicado no repositório; não é assinatura digital. O Customizr montado em pasta
(`criar-launcher.cmd`) avisa, mas não se atualiza sozinho: monte de novo ou use o instalado. O aviso pode ser desligado na própria janela. Rodando direto do código, não aparece nada. O botão só
existe pra quem já tem uma versão com atualizador: a primeira ainda precisa ser instalada à mão.

**Publicar uma versão** (quem cuida do programa): envie o código pra `seccond-branch` e rode `publicar-versao.cmd`.
Ele cria a etiqueta `mesa-v1.0.N`, e o GitHub (`.github/workflows/instalador.yml`) testa, monta e publica o
instalador, que é **público**: o `.exe` pra instalar à mão e o `.msi` que o botão "Atualizar" usa. Um envio comum de código não publica nada. Enquanto não houver nenhum instalador
publicado, vale o aviso antigo: botão **"Versão nova"** quando há mudança no código.

**Duas versões**: `criar-instalador.cmd` monta a **completa** (com o conteúdo dos livros que houver neste PC: nunca
publique). `criar-instalador.cmd /publico` monta a **pública**, em `mesa-pc\instalador\publico`, só com o **SRD 5.2.1**
(`resources/srd`: 339 magias, 330 monstros, 12 classes, itens, feats, espécies e antecedentes). A montagem apaga o que
sobrou da anterior e para se achar `seed/` dentro da versão pública. O pacote do SRD foi comparado com o documento
oficial: o texto que não bateu ficou de fora ou foi trocado pelo do SRD. `SrdContentTest` trava a entrada de outro conteúdo.

**Conteúdo dos livros**: o instalador publicado nunca leva `resources/seed` (a pasta fica fora do repositório, e o
fluxo para se encontrar qualquer coisa dela). Quem tem um programa montado em casa não perde o conteúdo ao atualizar:
ao abrir, ele guarda uma cópia em `<pasta do usuário>\.vttcaseiro\conteudo`, só naquele computador, e o programa
atualizado usa essa cópia. Nunca mande pra internet o instalador montado em casa.

## Rede: mestre, jogador ou espectador

Quem cria a mesa ("Hospedar aqui") é sempre o mestre. Quem entra ("Entrar numa mesa online", ou pelo navegador)
escolhe como:

- **Jogador**: joga com os personagens e tokens dele.
- **Mestre**: comanda a mesa; precisa da senha de mestre (se a mesa tiver uma).
- **Espectador**: só assiste. Vê o que os jogadores veem juntos (a visão somada dos tokens deles, sem nada oculto),
  conversa no chat (aparece "Nome (espectador)") e aponta no mapa, mas o servidor recusa qualquer mudança: mover
  ou criar token, ficha, desenho, porta, rolagem, loja... A escolha fica lembrada pra próxima vez. Na tela dele, as ferramentas de
  Tokens e Desenho somem e o desfazer também (sobra medir, apontar e ver tudo).

**Grupo:** qualquer jogador põe e tira coisas do baú e das moedas do grupo; quem está no grupo (e o nome dele) só o
mestre muda. Se um jogador tentar, o servidor mantém os membros e o nome e só aceita o baú.

## Rede: ninguém entra no lugar de outro jogador

Todo mundo entra com a mesma senha da mesa, e o id de cada jogador aparece pros outros (é o "dono" dos tokens).
Por isso cada programa (e cada navegador) tem também uma **chave secreta** guardada só nele. Na primeira vez que um
jogador entra, o servidor do mestre guarda a impressão dessa chave na pasta da mesa (`jogadores-chaves.json`); dali
em diante, aquele id só entra com a mesma chave. Quem tentar usar o id de outro recebe "Esse jogador já entrou na mesa
de outro computador".

Jogador trocou de computador, reinstalou ou limpou o navegador? Ele entra normalmente, como uma pessoa nova, e o
mestre usa **Rede > "Reconhecer jogador..."** pra devolver as fichas e os tokens dele.

## Rede: imagens, senha de mesa/mestre e reconexao

- **Imagens pela rede**: token/ficha/monstro/mapa agora levam a imagem
  junto quando sincronizados -- quem entra depois recebe as imagens que
  ja estavam em uso, e quem envia so manda cada imagem uma vez por
  conexao (deduplicado pelo mesmo hash do `ImageAssetStore`).
- **Senha de mesa e senha de mestre**: a aba "Rede" tem os campos pra
  digitar as duas, independentes e opcionais -- uma pra entrar na mesa
  (senha errada fecha a conexao), outra pra ser aceito como mestre
  (so habilitada se marcar "Entrar como mestre"; senha errada rebaixa
  pra jogador comum, sem avisar).
- **Reconexao sem perder posse de token**: o id de jogador agora e
  estavel por maquina (salvo em `~/.vttcaseiro/player-id.txt`), nao
  mais um id aleatorio novo a cada conexao -- reabrir o programa e
  reconectar devolve a posse dos proprios tokens em vez de criar um
  "jogador fantasma" novo.

Ver `HANDOFF.md` pra detalhes, o que foi testado e o que ficou de fora
em cada um.

## O que NAO tem ainda (de proposito)

- Validacao de dono de token na rede (`TokenModel.ownerId` existe mas o
  servidor ainda nao confere -- qualquer um move qualquer token).
- Aviso na tela de "perdeu conexao com o servidor".
- Tela de edicao de atributos/PV/CA/tracos de uma ficha ja criada (so da
  pra criar com nome, ou editar o JSON na mao).
- `MobSheetView` ainda nao le o retrato via galeria (so `imagePath`).
- Apagar uma imagem da galeria (`ImageGalleryView` so escolhe, nao
  remove).
- Transferir um item da Party pra uma ficha que nao seja a ultima
  aberta, e editar o dinheiro (`Money`) da Party.
- Fog of war (visao nebulosa por jogador) -- precisa de um conceito novo
  de visibilidade que hoje nao existe no modelo.
- Iniciativa, condicoes do token e templates de area pela rede (hoje sao
  locais desta janela -- ver secao acima e `HANDOFF.md`).
- Exaustao com niveis (hoje e "tem ou nao tem", o 5e 2024 tem 6 niveis).
- Compendio de regras (reaproveitando o pipeline do projeto irmao do
  Firecast).

## Antes de mexer no codigo

Leia o `HANDOFF.md` -- tem as decisoes de arquitetura, os porques delas,
e o que foi testado de verdade vs so revisado, rodada por rodada.

## Estrutura do codigo

```
com.vttcaseiro.model       -> GridSettings, TokenModel, SceneModel (dados
                               puros, sem JavaFX -- o que viaja pela rede
                               e o que fica salvo numa mesa)
com.vttcaseiro.character   -> CharacterSheet, CharacterTrait, Feat (idem,
                               dados puros)
com.vttcaseiro.character.prerequisite -> Prerequisite (interface, padrao
                               polimorfico) + LevelPrerequisite,
                               AbilityScorePrerequisite, FeatPrerequisite,
                               PrerequisiteAdapter (Gson)
com.vttcaseiro.inventory   -> Currency, Money, InventoryItem, Inventory --
                               usado pelo inventario individual da ficha
                               e pelo compartilhado da Party
com.vttcaseiro.party       -> Party (grupo: membros + inventario
                               compartilhado)
com.vttcaseiro.content     -> Source, SourceConfig, Feature, FeatureGrant,
                               Subclass, DndClass (modelo de classe de
                               D&D) + ClassJsonAnalyzer (logica de
                               importacao do 5etools, testada) +
                               ClassImporter (le o JSON de verdade --
                               ver HANDOFF.md pro que foi/nao foi testado)
com.vttcaseiro.dice        -> DiceRoller, RollResult, DiceException
                               (mesma matematica do dice_engine.lua do
                               projeto do Firecast; inclui vantagem/
                               desvantagem, testado de verdade)
com.vttcaseiro.repository  -> MesaRepository: a INTERFACE de armazenamento
                               de uma mesa. Services dependem dela, nunca
                               da implementacao concreta.
com.vttcaseiro.library     -> LibraryStorage: a UNICA implementacao de
                               MesaRepository hoje (pasta com mapas/ e
                               fichas/, Gson)
com.vttcaseiro.persistence -> SceneStorage (usado por LibraryStorage pra
                               salvar/carregar um SceneModel especifico)
com.vttcaseiro.service     -> MesaService, CharacterService, SceneService
                               (com SceneChangeListener), NetworkService --
                               a logica de verdade. Main.java so chama
                               estes, nunca mexe direto em model/net/
                               repository.
com.vttcaseiro.net         -> GameServer, ClientHandler, GameClient,
                               NetMessage, NetCodec, ImageCodec (protocolo
                               de rede, com heartbeat e validacao de
                               dono/mestre -- ver HANDOFF.md pro que foi
                               testado)
com.vttcaseiro.view        -> MapView, TokenNode (o mapa e os tokens),
                               CharacterSheetView (janela da ficha),
                               MobSheetView (janela da ficha de monstro),
                               ImageGalleryView (escolher uma imagem ja
                               guardada na mesa), MesaSelectorView (tela
                               inicial de escolher mesa), ChatListCell
                               (linha colorida do chat), SilhouetteIcon
                               (avatar padrao desenhado com formas, sem
                               imagem nenhuma)
com.vttcaseiro.app         -> Main (orquestrador fino -- monta a tela e
                               liga eventos aos servicos), LogEntry (uma
                               linha do chat, com tipo pra colorir),
                               AppSettings (lembra a pasta de mesas --
                               testado de verdade), Log (log central,
                               java.util.logging). Partes grandes da tela
                               ficam em classes proprias que o Main cria e
                               que o enxergam pelo campo `ui`:
                               GmTools (tabelas, baralhos, encontro),
                               NetworkActions (hospedar, entrar, ponte,
                               backups), InitiativePanel (fila de turnos,
                               relogio, iniciativa), PartyActions (grupo,
                               XP, moedas), SheetFiles (cofre, renomear,
                               apagar fichas e monstros), QuickNpc,
                               SoundTools, AzgaarWorlds, JournalAndNotes
                               (diario, anotacoes, folhetos, macros),
                               SheetTemplates (fichas em PDF, modulos) e
                               UpdateUi (versao nova). Funcao nova de uma
                               dessas areas vai na classe dela, nao no Main.
```

## Visual

Tema escuro via `src/main/resources/style.css` (nao mais estilo inline
espalhado), layout em abas (Mapa/Fichas/Rede) com o chat sempre visivel
ao lado (nunca escondido atras de aba, igual Foundry), paineis
redimensionaveis (`SplitPane`).
