package com.example.loglife.notifications

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.loglife.data.model.Plan
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlanRemindersTest {

    @Test
    fun `copyFor formats on-time notification`() {
        val (title, body) = PlanReminders.copyFor("Gym", "09:00", 0)
        assertThat(title).isEqualTo("Time for Gym (09:00)")
        assertThat(body).isEqualTo("Tap Start now to begin logging.")
    }

    @Test
    fun `copyFor formats early reminder`() {
        val (title, body) = PlanReminders.copyFor("Gym", "09:00", -10)
        assertThat(title).isEqualTo("Gym in 10m (09:00)")
        assertThat(body).isEqualTo("Coming up soon.")
    }

    @Test
    fun `copyFor formats late reminder`() {
        val (title, body) = PlanReminders.copyFor("Gym", "09:00", 10)
        assertThat(title).isEqualTo("Gym was planned for 09:00")
        assertThat(body).isEqualTo("Not started yet.")
    }

    @Test
    fun `schedule sets an alarm and cancel removes it`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(AlarmManager::class.java)
        val shadowAm = shadowOf(am)
        val now = 1_700_000_000_000L
        val plannedAt = now + TimeUnit.MINUTES.toMillis(30)
        val plan = Plan(id = 42L, eventId = 1L, plannedAt = plannedAt, remindOffsetMin = 0)

        PlanReminders.schedule(context, plan, now = now)
        assertThat(shadowAm.scheduledAlarms).hasSize(1)
        assertThat(shadowAm.scheduledAlarms.first().triggerAtTime).isEqualTo(plannedAt)

        PlanReminders.cancel(context, plan.id)
        assertThat(shadowAm.scheduledAlarms).isEmpty()
    }

    @Test
    fun `schedule with null offset cancels instead of scheduling`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(AlarmManager::class.java)
        val shadowAm = shadowOf(am)
        val now = 1_700_000_000_000L
        val plan = Plan(id = 7L, eventId = 1L, plannedAt = now + TimeUnit.MINUTES.toMillis(30), remindOffsetMin = null)

        PlanReminders.schedule(context, plan, now = now)
        assertThat(shadowAm.scheduledAlarms).isEmpty()
    }
}
