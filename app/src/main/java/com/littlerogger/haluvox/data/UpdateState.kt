package com.littlerogger.haluvox.data

/** O que as telas mostram sobre atualizações. [version] só existe quando há uma mais nova que a instalada. */
data class UpdateState(
    val version: String? = null,
    val notes: String = "",
    val checking: Boolean = false,
    /** Baixando (0 a 1); null quando não está baixando nem instalando. */
    val progress: Float? = null,
    /** Última procura que deu certo, em milissegundos. */
    val checkedAt: Long = 0,
    /** Atualizar sozinho de madrugada. */
    val automatic: Boolean = true,
)
