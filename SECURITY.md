# SECURITY — Modelo de Ameaças e Procedimentos de Emergência

## 1. Princípios obrigatórios
- **Nunca** solicite, digite ou armazene *seed phrase* de carteira principal.
- **Nunca** armazene chaves privadas em texto puro nem faça commit de credenciais/keystores no GitHub.
- `android:allowBackup="false"` e regras de exclusão em `data_extraction_rules.xml` impedem backup automático em nuvem.
- **Saques autônomos são bloqueados por arquitetura**: o aplicativo nunca implementa endpoints de transferência/saque sem ação independente do usuário.

## 2. Proteção local no Android
- `KeystoreManager` utiliza **Android Keystore (AES-256-GCM)** com IV aleatório por cifragem.
- Limitação conhecida: em dispositivos com *root*, malware com privilégios elevados ou depuração ativa, dados carregados em memória podem ser expostos. Para qualquer uso real futuro, utilize uma **carteira agente separada** (API wallet) na Hyperliquid com capital limitado.

## 3. Portão de Execução Real (`LiveExecutionGate`)
O aplicativo sempre inicia em **Observação**. Para habilitar **Execução Real**, todos os critérios precisam estar satisfeitos:
1. Testes automatizados verificados.
2. Endereço público (`0x...`) válido.
3. Limites de risco confirmados explicitamente pelo usuário.
4. Validação prévia na Testnet concluída.
5. Módulo criptográfico de assinatura EIP-712 / msgpack habilitado e auditado.

## 4. Procedimento de emergência (KILL SWITCH)
1. Toque no botão **KILL** no canto superior direito de qualquer tela e confirme **Bloquear agora**.
2. Todas as novas ordens (simuladas ou reais) ficam imediatamente bloqueadas.
3. Caso possua posições abertas em uma conta real da Hyperliquid, confira e feche-as também diretamente na interface oficial da Hyperliquid se houver falha de rede no celular.
4. Revise os logs em **Configurações → Logs de Diagnóstico** antes de redefinir o Kill Switch.
