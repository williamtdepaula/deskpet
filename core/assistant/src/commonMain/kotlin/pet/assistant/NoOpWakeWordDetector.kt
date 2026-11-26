package pet.assistant

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import pet.domain.WakeWordDetector

class NoOpWakeWordDetector : WakeWordDetector {
    override fun detections(): Flow<Unit> = emptyFlow()
}
