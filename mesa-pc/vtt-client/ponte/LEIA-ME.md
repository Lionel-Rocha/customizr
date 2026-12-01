# Ponte do Customizr

A ponte deixa os jogadores entrarem na sua mesa pela internet **sem ninguém abrir porta no
roteador** e sem Tailscale. Ela roda num computador que tem uma porta aberta para a internet
(um servidor/VPS) e só **repassa** os dados: a mesa continua rodando no PC do mestre, com as
fichas, mapas e o salvamento lá.

```
 Jogador ──►  PONTE (servidor com porta aberta)  ◄── Mestre (PC de casa)
             liga um no outro pelo código da mesa
```

Uma ponte serve muitas mesas ao mesmo tempo (cada mesa tem um código próprio), então um grupo
de amigos pode dividir uma só.

## 1. Onde rodar

Qualquer computador sempre ligado com uma porta TCP aberta para a internet:

- **AWS Lightsail em São Paulo**: o menor plano Linux com IPv4 (0,5 GB de memória) deve bastar.
  Crie um **IP estático** e ligue ele ao servidor (senão o endereço pode mudar). Em São Paulo esse
  plano inclui cerca de 0,5 TB por mês, somando o que entra e o que sai; o excesso de saída é
  cobrado. **Servidor parado também é cobrado**: pra parar de pagar, apague o servidor e o IP.
- **Um VPS barato** (Hetzner, Contabo, DigitalOcean, Vultr...) — o mais simples.
- **Camada gratuita de nuvem** (por exemplo Oracle Cloud "Always Free" ou Google Cloud e2-micro):
  sem custo, mas precisa criar a conta e liberar a porta no painel deles.
- Um PC de um amigo que já tem porta aberta (mas aí ele mesmo poderia hospedar a mesa).

A ponte usa pouquíssima memória (~60 MB) e quase nenhuma CPU.

## 2. Gerar o arquivo da ponte

No seu PC, dois cliques em **`Criar ponte do Customizr.cmd`** (pasta `vtt-caseiro-classes`).
Ele cria a pasta **`Customizr-Ponte`** com o `customizr-ponte.jar` e estes arquivos.
Copie essa pasta para o servidor.

## 3. Rodar no servidor

Precisa de **Java 25 ou mais novo** no servidor (`java -version`).

**Linux, jeito mais fácil (instala tudo de uma vez):**
```
cd Customizr-Ponte
sudo sh instalar-no-servidor.sh        # porta 55070
```
Instala o Java 25 se precisar, copia a ponte pra `/opt/customizr-ponte`, cria a chave dos mestres
e o limite de dados (passo 4), cria o serviço que liga sozinho e libera a porta no firewall do próprio servidor (inclusive o iptables que vem fechado no
Oracle Cloud). Falta só liberar a porta no painel do provedor, se ele tiver firewall.

**Linux, rápido (pra testar):**
```
cd Customizr-Ponte
./rodar-ponte.sh            # porta 55070
```

**Linux, de vez (liga sozinho quando o servidor reinicia):**
```
sudo mkdir -p /opt/customizr-ponte
sudo cp customizr-ponte.jar /opt/customizr-ponte/
sudo cp customizr-ponte.service /etc/systemd/system/
sudo install -m 600 /dev/null /etc/customizr-ponte.env
sudo nano /etc/customizr-ponte.env     # PONTE_CHAVE=... e PONTE_LIMITE_GB=400
sudo systemctl enable --now customizr-ponte
sudo systemctl status customizr-ponte
```

**Docker:**
```
docker build -t customizr-ponte .
docker run -d --restart unless-stopped -p 55070:55070 --env-file ponte.env -v customizr-ponte:/dados --name ponte customizr-ponte
```

(`ponte.env` tem duas linhas: `PONTE_CHAVE=...` e `PONTE_LIMITE_GB=400`.)

**Windows:** `rodar-ponte.cmd`. Os jeitos "rápido" e Windows, sem essas variáveis, ligam a ponte
**sem chave e sem limite**: use só pra testar.

Depois **libere a porta 55070 (TCP)** no firewall do servidor e, se for nuvem, no painel do
provedor ("security list" / "firewall rules").

Teste: abra `http://ENDERECO-DO-SERVIDOR:55070` no navegador — deve aparecer a página do
Customizr pedindo o código da mesa.

## 4. Chave dos mestres e limite de dados

Ficam em `/etc/customizr-ponte.env` (só o administrador do servidor lê):

- **`PONTE_CHAVE`**: só quem tem essa chave **abre mesa** na ponte. Passe só pros mestres; os
  **jogadores não precisam** dela. Ela nunca passa pela rede (o programa só prova que a conhece).
  Pra ver: `sudo grep PONTE_CHAVE /etc/customizr-ponte.env`. Precisa ter pelo menos 16 letras.
- **`PONTE_LIMITE_GB`**: quando o mês chega nesse valor (entrada + saída), a ponte **para de
  repassar** até o mês virar (no horário UTC). A conta sobrevive a reinícios, mas é aproximada e
  não inclui outros gastos do servidor: deixe abaixo do plano e crie também um alerta de gastos no
  provedor.

Mudou o arquivo? `sudo systemctl restart customizr-ponte` (quem estiver jogando cai e volta sozinho).

A ponte também limita conexões e tentativas de código ou chave erradas por endereço, e fecha
sozinha as conexões que travaram. Pra acompanhar: `journalctl -u customizr-ponte -f`.

## 5. Usar

**Mestre:** aba **Rede** (último ícone da barra da direita) > "Hospedar aqui" > abra
**"▸ Senhas, criptografia e ponte"** > digite o endereço do servidor e a **chave da ponte** >
**Abrir mesa na ponte** > **Copiar convite**. O endereço e a chave ficam guardados neste computador:
das próximas vezes, ao abrir a mesa, ela já entra na ponte sozinha. O código é sempre o mesmo para
cada mesa.

**Jogador (programa):** na tela inicial, **"Entrar numa mesa online"** (ou, já dentro de uma mesa,
painel **Rede** > "Entrar numa mesa online...") e cole o **convite** (ex.: `K7P-Q2X@meuservidor.com`).
Depois da primeira vez, ou se a ponte já vier no programa, basta o **código** (`K7P-Q2X`). Se a mesa
usa criptografia, o programa descobre sozinho.

**Todos precisam da mesma versão do programa.** Programas antigos não abrem mesa numa ponte com
chave. Pra ponte já vir no programa, ponha o endereço em
`src/main/resources/ponte-padrao.properties` antes de gerar o instalador (**só o endereço, nunca a
chave**).

**Jogador (navegador):** `http://ENDERECO-DO-SERVIDOR:55070/?mesa=K7P-Q2X`.

## Segurança

- A senha da mesa continua valendo (quem confere é o PC do mestre, não a ponte).
- Com **TLS** ligado no mestre, o jogo pelo programa vai criptografado
  **de ponta a ponta**: a ponte não consegue ler nada, e o jogador confere o código da mesa do
  mestre como sempre.
- Pelo **navegador**, a passagem pela ponte é sem criptografia (http). Para conversa/senha mais
  protegidas, prefira o programa com TLS.
- Os **sons** passam pela ponte também; o programa confere a impressão digital (SHA-256) de cada
  arquivo, então ninguém no caminho consegue trocar um som.
- Só o mestre que registrou um código consegue usar esse código (cada mesa tem um segredo
  guardado no arquivo `ponte.properties` da mesa).
