# Servidor 24h do Customizr

A mesa mora aqui, não no PC do mestre: os jogadores entram quando quiserem, mesmo com o PC do mestre desligado.
É a ponte de sempre com as mesas rodando dentro dela, então o programa (e o navegador) entram como numa mesa pela ponte.

## No Railway

1. Novo serviço a partir do repositório, branch `seccond-branch`.
2. Settings > Root Directory: `mesa-pc/vtt-client`.
3. Variáveis:
   - `RAILWAY_DOCKERFILE_PATH` = `nuvem/Dockerfile`
   - `PONTE_CHAVE` = uma chave longa e aleatória (no Railway: `${{secret(32)}}`). Só os mestres recebem essa chave.
   - `PORT` = `55070`
   - `PONTE_LIMITE_GB` (opcional) = limite de dados por mês
4. Volume montado em `/dados` (sem ele, as mesas somem a cada atualização).
5. Networking > TCP Proxy na porta `55070`: o endereço que aparecer (ex.: `xxx.proxy.rlwy.net:12345`) é o endereço do
   servidor. Ele vai em `src/main/resources/ponte-padrao.properties` (só o endereço, nunca a chave) ou, no programa,
   em Rede > "Senhas, criptografia e ponte".

## No programa

- Mestre: painel Rede > "Levar esta mesa pra nuvem (24h)...". Pede a senha de mestre (obrigatória) e a da mesa
  (opcional), cria a mesa no servidor, copia a mesa daqui pra ela e abre já como mestre. Depois é só clicar nela na tela
  inicial, em "Mesas online".
- Jogadores: "Entrar numa mesa online" com o convite (`CODIGO@endereço`). Da próxima vez, um clique na tela inicial.

## O que fica guardado

`/dados/mesas/<CODIGO>/`: `mesa.json` (nome, código e senhas), `estado.json` (cena do grupo, fichas, monstros,
diário, notas, lojas; gravado a cada 10 s quando muda), `imagens/` e `jogadores.json`.
