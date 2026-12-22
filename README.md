# Quant Scan (Android)

Aplicativo Android nativo de análise quantitativa e simulação operacional integrado à **Hyperliquid**, com arquitetura 100% local, sem servidores próprios, sem Chaquopy/Python e sem APIs externas de IA.

## Funcionalidades principais
- **Dados de mercado reais da Hyperliquid** (`POST /info` e WebSocket `wss://api.hyperliquid.xyz/ws` / testnet): `metaAndAssetCtxs`, `candleSnapshot`, `allMids`, `clearinghouseState`, `openOrders` e `l2Book`.
- **WebSocket resiliente**: reconexão automática com backoff exponencial (1s até 30s), tratamento de mensagens inválidas e indicador visual de status.
- **Quant Engine nativo em Kotlin**: pré-processamento com retornos logarítmicos e clipping MAD, volatilidade EWMA ($\lambda=0{,}94$) e GARCH(1,1), 12 features alinhadas sem *look-ahead bias*, Regressão Ridge (Cholesky) com validação temporal fora da amostra, classificador de regimes e simulação de Monte Carlo por *block bootstrap* de resíduos.
- **Risk Engine independente**: Kelly fracionado ajustado por custos e confiança, CVaR 5%, limites de exposição/perda diária/drawdown, circuit breakers e botão global **KILL SWITCH**.
- **Carteira e Reinvestimento**: modo real somente leitura (endereço público `0x...`) ou modo simulado claramente rotulado. Reinvestimento aplicável **apenas** a lucro realizado e reconciliado.
- **Simulador & Backtesting Walk-Forward**: custos (taxas + slippage), funding, alavancagem, stop-loss e take-profit.
- **Persistência local (Room)**: candles, decisões, trades, curva patrimonial e logs de diagnóstico com política de retenção configurável.

## Modos de operação
1. **Observação** (padrão inicial): monitora preços, candles e sinais sem enviar ordens.
2. **Simulação**: permite simular ordens aprovadas pelo Risk Engine com registro local.
3. **Execução Real** (bloqueada por padrão): requer checklist completo de segurança, validação na Testnet e implementação/habilitação explícita do módulo de assinatura EIP-712 + msgpack para carteira agente.

## Como compilar o APK pelo celular (sem Android Studio)
Este projeto foi estruturado para compilação automática no GitHub Actions em `https://github.com/ZAC-afkhub/quant-scan`:

1. Extraia o ZIP do projeto e envie os arquivos para o repositório `quant-scan` no GitHub (pelo navegador mobile, GitHub Mobile ou app Git como Termux/Spck).
2. Abra o repositório no GitHub e toque na aba **Actions**.
3. Selecione o workflow **Build Quant Scan Android APK**.
4. Toque em **Run workflow** (ou faça um push na branch `main`).
5. Aguarde a conclusão do job **Test & Build Debug APK** (executa `gradle testDebugUnitTest` e `gradle assembleDebug`).
6. Na página da execução concluída, role até **Artifacts** e baixe `quant-scan-debug-apk`.
7. Extraia o arquivo baixado no celular e instale o `.apk` (habilitando "Instalar apps desconhecidos" para seu gerenciador de arquivos/navegador se solicitado).

## APK Release assinado (opcional)
O workflow inclui um job manual opcional `build-release-signed` que só executa se os segredos abaixo estiverem configurados em *Settings → Secrets and variables → Actions*:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_STORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

Nunca envie `.keystore`, `.jks` ou senhas para o repositório.

## Limitações conhecidas
- **Assinatura de ordens reais (`/exchange`)**: os payloads oficiais (`OrderActionPayload`, `CancelActionPayload`, formatação de preço/lote) e o portão de segurança (`LiveExecutionGate`) estão implementados. O envio assinado em produção exige a inclusão e validação de uma biblioteca criptográfica secp256k1/keccak/msgpack compatível com o envelope EIP-712 da Hyperliquid e testes completos na **Testnet** antes de qualquer uso real.
- **Execução em segundo plano no Android**: sistemas Android aplicam restrições de bateria/Doze; o app usa `ForegroundService` opcional e `WorkManager`, mas não garante execução ininterrupta se o SO encerrar o processo ou cortar a rede.
- **Resultados quantitativos**: previsões e backtests históricos **não** garantem lucro nem desempenho futuro.
