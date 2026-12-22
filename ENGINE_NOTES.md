# ENGINE_NOTES — Quant Engine & Risk Engine

## 1. Pré-processamento (`Preprocessor.kt`)
- Retornos logarítmicos: $r_t = \ln(P_t / P_{t-1})$.
- Deduplicação e ordenação temporal estrita por `openTimeMs`.
- Detecção de lacunas (gaps > 1,5x intervalo esperado).
- Winsorização de outliers via **MAD** (Median Absolute Deviation) escalado por $1{,}4826$.
- Normalização Z-score ajustada **somente** na janela de treino (sem *look-ahead bias*), com clipping em $[-5, +5]$.

## 2. Volatilidade (`VolatilityModels.kt`)
- **EWMA** ($\lambda = 0{,}94$): $\sigma_t^2 = \lambda \sigma_{t-1}^2 + (1-\lambda) r_{t-1}^2$.
- **GARCH(1,1)** nativo estacionário ($\alpha = 0{,}08$, $\beta = 0{,}88$, $\omega = \sigma_{LR}^2 (1 - \alpha - \beta)$).
- Multiplicador de exposição automático: reduz exposição até 0,35x quando a razão volatilidade recente / histórica ultrapassa $2{,}2$.

## 3. Variáveis quantitativas (`FeatureExtractor.kt`)
12 features calculadas usando apenas barras $\le t$:
- `mom_short_5`, `mom_mid_15`, `mom_long_30` (retornos logarítmicos)
- `mean_rev_z` (inverso do z-score de 20 barras)
- `volume_anomaly` (volume atual / média 20 - 1)
- `flow_proxy` (viés da barra ponderado por volume relativo)
- `ewma_vol`
- `risk_adj_return` (média / desvio em 15 barras)
- `funding_rate` (escalado)
- `liquidity_score` (log do volume diário notional)
- `trend_strength` (Efficiency Ratio direcional)
- `regime_shift` (razão EWMA atual / 20 barras atrás - 1)

## 4. Modelos preditivos & Validação
- **Regressão Ridge** (`RidgeRegressionModel.kt`): resolve $(X^T X + \alpha I) w = X^T y$ via decomposição de Cholesky nativa em Kotlin. Split temporal 75%/25% fora da amostra (OOS) calculando **Spearman IC**, **t-statistic** e $R^2$.
- **Classificador de Regimes** (`RegimeClassifier.kt`): classifica probabilidades normalizadas entre `BULL_TREND`, `BEAR_TREND`, `SIDEWAYS`, `HIGH_VOL` e `LOW_VOL`.
- **Ensemble**: pondera a previsão da Ridge com o viés do regime conforme o IC OOS.

## 5. Monte Carlo (`MonteCarloSimulator.kt`)
- *Block bootstrap* de resíduos (bloco padrão = 4 barras) para preservar autocorrelação de curto prazo.
- Calcula retorno esperado, mediana, probabilidade de perda, **VaR 95%**, **CVaR 5%** (média dos piores 5% dos cenários), intervalo de confiança 95% e drawdown extremo.

## 6. Critérios de decisão & Risk Engine
Uma operação só recebe sinal `COMPRA`/`VENDA` se:
- Qualidade dos dados $\ge 0{,}35$ e amostra mínima $\ge 60$ candles.
- Confiança estatística $\ge$ limiar mínimo configurado.
- $|E[r]| > 1{,}15 \times \text{custo ida-e-volta (taxas + slippage + funding)}$.

O `RiskEngine` é independente e pode bloquear qualquer sinal por:
- **KILL SWITCH** ativo.
- Perda diária ou drawdown acima do limite.
- CVaR 5% acima do teto configurado.
- Baixa liquidez diária.
- Tamanho pelo **Kelly fracionado** ajustado por custo, confiança e volatilidade abaixo do mínimo notional.
