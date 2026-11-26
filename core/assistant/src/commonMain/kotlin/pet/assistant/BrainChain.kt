package pet.assistant

import kotlinx.coroutines.CancellationException
import pet.domain.Brain
import pet.domain.BrainRequest
import pet.domain.BrainResult
import pet.domain.BrainRouter
import pet.domain.ChainOutcome

class BrainChain(private val brains: List<Brain>) : BrainRouter {
    override suspend fun route(request: BrainRequest): ChainOutcome {
        for (brain in brains) {
            val result = try {
                brain.handle(request)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                BrainResult.Failed(error.message ?: "Erro inesperado")
            }
            if (result != null) return ChainOutcome(result, brain.id)
        }
        return ChainOutcome(BrainResult.Failed("Não sei fazer isso ainda."), null)
    }
}
