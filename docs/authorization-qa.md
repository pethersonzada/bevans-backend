# Validação de autorização da API

Em ambiente isolado, prepare dois passageiros fictícios e um motorista de teste. Crie turmas com vínculos distintos.

- Consulte a própria turma com uma identidade autorizada.
- Tente consultar uma turma sem vínculo e confirme que nenhum dado privado é retornado.
- Verifique que a identidade de passageiro não consegue executar operações reservadas ao motorista.
- Revogue o vínculo de teste e repita a consulta de localização.

Compare o resultado com o contrato da versão em teste; não presuma um código HTTP específico. Registre SHA, cenário e resultado, sem tokens ou dados pessoais. Não execute contra produção.

[Contratos da API](../README.md)
