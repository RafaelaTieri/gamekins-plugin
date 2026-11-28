package org.gamekins.gamapi

import hudson.Extension
import hudson.model.AsyncPeriodicWork
import hudson.model.Job
import hudson.model.TaskListener
import hudson.model.User
import jenkins.model.Jenkins
import org.gamekins.GameUserProperty

/** Reconcile local sources first, then publish pending statements on Jenkins' background worker. */
@Extension
class GamApiSourceReconciliation internal constructor(
    private val publisher: GamApiEventPublisher = GamApiEventPublisher()
) : AsyncPeriodicWork("Gamekins GamAPI source reconciliation") {
    override fun getRecurrencePeriod(): Long = 60_000L
    override fun getInitialDelay(): Long = recurrencePeriod

    override fun execute(listener: TaskListener) {
        val recorder = GamApiCompletionRecorder()
        for (user in User.getAll()) {
            if (Thread.currentThread().isInterrupted) return
            val property = user.getProperty(GameUserProperty::class.java) ?: continue
            for (name in property.getGamApiCompletionSources().map { it.jobFullName }.distinct()) {
                val job = Jenkins.get().getItemByFullName(name, Job::class.java)
                if (job == null) listener.error("[Gamekins GamAPI] A source job is unavailable; source retained")
                else recorder.reconcile(property, job, listener)
            }
        }
        // Include jobs whose outboxes already exist even if no user source is currently loaded.
        for (job in Jenkins.get().getAllItems(Job::class.java)) {
            if (Thread.currentThread().isInterrupted) return
            publisher.publish(job, listener)
        }
    }
}
