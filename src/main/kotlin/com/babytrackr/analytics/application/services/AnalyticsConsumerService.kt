package com.babytrackr.analytics.application.services

import com.babytrackr.analytics.application.mapper.EventTransformer
import com.babytrackr.analytics.domain.enums.DiaperType
import com.babytrackr.analytics.domain.enums.EventType
import com.babytrackr.analytics.domain.enums.OperationType
import com.babytrackr.analytics.infrastructure.model.EventContext
import com.babytrackr.analytics.infrastructure.model.EventMessage
import com.babytrackr.analytics.infrastructure.repositories.DailyDiaperSummary
import com.babytrackr.analytics.infrastructure.repositories.DailyDiaperSummaryRepository
import com.babytrackr.analytics.infrastructure.repositories.DailyFeedSummary
import com.babytrackr.analytics.infrastructure.repositories.DailyFeedSummaryRepository
import com.babytrackr.analytics.infrastructure.repositories.DailySleepSummary
import com.babytrackr.analytics.infrastructure.repositories.DailySleepSummaryRepository
import com.babytrackr.analytics.infrastructure.repositories.DiaperEvent
import com.babytrackr.analytics.infrastructure.repositories.DiaperEventRepository
import com.babytrackr.analytics.infrastructure.repositories.FeedEvent
import com.babytrackr.analytics.infrastructure.repositories.FeedEventRepository
import com.babytrackr.analytics.infrastructure.repositories.SleepEvent
import com.babytrackr.analytics.infrastructure.repositories.SleepEventRepository
import jakarta.persistence.EntityNotFoundException
import jakarta.transaction.Transactional
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.ZoneOffset

@Service
class AnalyticsConsumerService(
    private val dailySleepSummaryRepository: DailySleepSummaryRepository,
    private val dailyFeedSummaryRepository: DailyFeedSummaryRepository,
    private val dailyDiaperSummaryRepository: DailyDiaperSummaryRepository,
    private val feedEventRepository: FeedEventRepository,
    private val diaperEventRepository: DiaperEventRepository,
    private val sleepEventRepository: SleepEventRepository,
    private val eventTransformer: EventTransformer
) {

    companion object {
        private val logger: Logger = LoggerFactory.getLogger(AnalyticsConsumerService::class.java)
    }

    fun processEvent(message: EventMessage) {

        logger.info(
            "Processing {} event {}",
            message.operationType,
            message.eventId
        )

        when(message.eventType) {
            EventType.FEED -> processFeedEvent(message)
            EventType.DIAPER -> processDiaperEvent(message)
            EventType.SLEEP -> processSleepEvent(message)
            }
        }

    private fun getFeedSummary(babyId: Long, date:LocalDate): DailyFeedSummary {
        return dailyFeedSummaryRepository.findByBabyIdAndDate(babyId, date)
            ?: DailyFeedSummary(
                babyId = babyId,
                date = date,
            )
    }
    private fun getDiaperSummary(babyId: Long, date:LocalDate): DailyDiaperSummary {
        return dailyDiaperSummaryRepository.findByBabyIdAndDate(babyId, date)
            ?: DailyDiaperSummary(
                babyId = babyId,
                date = date,
            )
    }
    private fun getSleepSummary(babyId: Long, date:LocalDate): DailySleepSummary {
        return dailySleepSummaryRepository.findByBabyIdAndDate(babyId, date)
            ?: DailySleepSummary(
                babyId = babyId,
                date = date,
            )
    }

    private fun getFeedEventOrThrow(message: EventMessage): FeedEvent {
        return feedEventRepository.findByEventId(message.eventId)
            ?: throw EntityNotFoundException("Feed event ${message.eventId} not found.")
    }

    private fun getDiaperEventOrThrow(message: EventMessage): DiaperEvent {
        return diaperEventRepository.findByEventId(message.eventId)
            ?: throw EntityNotFoundException("Diaper event ${message.eventId} not found.")
    }

    private fun getSleepEventOrThrow(message: EventMessage): SleepEvent {
        return sleepEventRepository.findByEventId(message.eventId)
            ?: throw EntityNotFoundException("Sleep event ${message.eventId} not found.")
    }

    private fun getEventContext(message: EventMessage): EventContext {
        return EventContext(
            babyId = message.babyId,
            date = message.eventTime
                .atZone(ZoneOffset.UTC)
                .toLocalDate()
        )
    }

    private fun logSummaryUpdate(
        type: EventType,
        babyId: Long
    ) {
        logger.info("Updated {} summary for baby {}", type, babyId)
    }

    private fun logDeleteMessage(
        type: EventType,
        message: EventMessage
    ) {
        logger.info("Deleting {} event {}", type, message.eventId)
    }


    @Transactional
    fun processFeedEvent(message: EventMessage) {
        val (babyId, date) = getEventContext(message)


        when (message.operationType) {
           OperationType.CREATE -> {
               val feedEvent = eventTransformer.toFeedEvent(message)

               val summary = getFeedSummary(babyId, date)

               feedEventRepository.save(feedEvent)

               summary.totalFeedings++
               summary.totalOunces += feedEvent.feedingAmountOz

               dailyFeedSummaryRepository.save(summary)

               logSummaryUpdate(EventType.FEED, babyId)
           }

           OperationType.UPDATE -> {

               val payload = eventTransformer.toFeedPayload(message)
               val existingEvent = getFeedEventOrThrow(message)

               // Determine the original and corrected feeding amounts
               val previousFeedingAmount = existingEvent.feedingAmountOz
               val newFeedingAmount = payload.feedingAmount

               val delta = (newFeedingAmount - previousFeedingAmount)

               // Determine the original and corrected dates
               val oldDate = existingEvent.createdOn
                   .atZone(ZoneOffset.UTC)
                   .toLocalDate()

               val newDate = message.eventTime
                   .atZone(ZoneOffset.UTC)
                   .toLocalDate()

               if (oldDate == newDate) {
                   // Same day: only adjust the feeding amount
                   val dailySummary = dailyFeedSummaryRepository
                       .findByBabyIdAndDate(babyId, oldDate)
                       ?: error("Missing feed summary for $babyId and $oldDate")

                   dailySummary.totalOunces += delta

                   dailyFeedSummaryRepository.save(dailySummary)
               } else {
                   // Different day: remove the original summary

                   val oldSummary = dailyFeedSummaryRepository
                       .findByBabyIdAndDate(babyId, oldDate)
                       ?: error("Missing feeding summary for $babyId and $oldDate")

                   oldSummary.totalFeedings--
                   oldSummary.totalOunces -= previousFeedingAmount

                   dailyFeedSummaryRepository.save(oldSummary)

                   // Add to the corrected date's summary
                   val newSummary = getFeedSummary(babyId, newDate)
                   newSummary.totalFeedings++
                   newSummary.totalOunces += newFeedingAmount

                   dailyFeedSummaryRepository.save(newSummary)
               }

               existingEvent.feedingAmountOz = newFeedingAmount
               existingEvent.createdOn = message.eventTime

               feedEventRepository.save(existingEvent)

               logSummaryUpdate(EventType.FEED, babyId)
           }

           OperationType.DELETE -> {
               val existingEvent = getFeedEventOrThrow(message)

               val eventDate = existingEvent.createdOn
                   .atZone(ZoneOffset.UTC)
                   .toLocalDate()

               // Retrieve the summary for that date
               val dailySummary = dailyFeedSummaryRepository
                   .findByBabyIdAndDate(babyId, eventDate)
               ?: error("Missing feeding summary for $babyId and $eventDate")

               // Remove the feeding from the summary
               dailySummary.totalFeedings--
               dailySummary.totalOunces -= existingEvent.feedingAmountOz

               dailyFeedSummaryRepository.save(dailySummary)

               logDeleteMessage(EventType.FEED, message)

               feedEventRepository.delete(existingEvent)

               logSummaryUpdate(EventType.FEED, babyId)
           }
        }
    }

    private fun incrementDiaperType(
        summary: DailyDiaperSummary,
        diaperType: DiaperType
    ) {
        when (diaperType) {
            DiaperType.WET -> summary.totalWetDiapers++
            DiaperType.SOLID -> summary.totalSolidDiapers++
            DiaperType.MIXED -> summary.totalMixedDiapers++
        }
    }

    private fun decrementDiaperType(
        summary: DailyDiaperSummary,
        diaperType: DiaperType
    ) {
        when (diaperType) {
            DiaperType.WET -> summary.totalWetDiapers--
            DiaperType.SOLID -> summary.totalSolidDiapers--
            DiaperType.MIXED -> summary.totalMixedDiapers--
        }
    }

    @Transactional
    fun processDiaperEvent(message: EventMessage) {

        val (babyId, date) = getEventContext(message)

        when (message.operationType) {
            OperationType.CREATE -> {
                val diaperEvent = eventTransformer.toDiaperEvent(message)
                val summary = getDiaperSummary(babyId, date)

                diaperEventRepository.save(diaperEvent)

                summary.totalDiaperChanges++

                incrementDiaperType(summary, diaperEvent.diaperType)

                dailyDiaperSummaryRepository.save(summary)

                logSummaryUpdate(EventType.DIAPER, babyId)
            }

            OperationType.UPDATE -> {
                val payload = eventTransformer.toDiaperPayload(message)

                val newDiaperType = payload.diaperType

                val existingEvent = getDiaperEventOrThrow(message)

                val previousDiaperType = existingEvent.diaperType

                val oldDate = existingEvent.createdOn
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                val newDate = message.eventTime
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                if (oldDate == newDate) {
                    val summary = getDiaperSummary(babyId, newDate)

                    decrementDiaperType(summary,previousDiaperType)

                    incrementDiaperType(summary,newDiaperType)

                    dailyDiaperSummaryRepository.save(summary)
                } else {
                    val oldSummary = dailyDiaperSummaryRepository
                        .findByBabyIdAndDate(babyId, oldDate)
                        ?: error("Missing diaper summary for $babyId and $oldDate")

                    decrementDiaperType(oldSummary,previousDiaperType)

                    oldSummary.totalDiaperChanges--

                    dailyDiaperSummaryRepository.save(oldSummary)

                    val newSummary = getDiaperSummary(babyId, newDate)

                    incrementDiaperType(newSummary,newDiaperType)

                    newSummary.totalDiaperChanges++

                    dailyDiaperSummaryRepository.save(newSummary)
                }

                existingEvent.diaperType = newDiaperType
                existingEvent.createdOn = message.eventTime

                diaperEventRepository.save(existingEvent)

                logSummaryUpdate(EventType.DIAPER, babyId)
            }

            OperationType.DELETE -> {
                val existingEvent = getDiaperEventOrThrow(message)

                val existingDiaperType = existingEvent.diaperType

                val eventDate = existingEvent.createdOn
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                val summary = dailyDiaperSummaryRepository
                    .findByBabyIdAndDate(babyId, eventDate)
                    ?: error("Missing diaper summary for $babyId and $eventDate")

                summary.totalDiaperChanges--
                decrementDiaperType(summary,existingDiaperType)

                dailyDiaperSummaryRepository.save(summary)

                logDeleteMessage(EventType.DIAPER, message)

                diaperEventRepository.delete(existingEvent)

                logSummaryUpdate(EventType.DIAPER, babyId)
            }
        }
    }

    @Transactional
    fun processSleepEvent(message: EventMessage) {
        val (babyId, date) = getEventContext(message)

        when (message.operationType) {
            OperationType.CREATE -> {
                val sleepEvent = eventTransformer.toSleepEvent(message)
                val summary = getSleepSummary(babyId, date)

                sleepEventRepository.save(sleepEvent)

                summary.totalSleepSessions++
                summary.totalSleepMinutes += sleepEvent.sleepDurationMinutes

                dailySleepSummaryRepository.save(summary)

                logSummaryUpdate(EventType.SLEEP, babyId)
            }

            OperationType.UPDATE -> {
                val payload = eventTransformer.toSleepPayload(message)
                val existingEvent = getSleepEventOrThrow(message)

                val previousSleepDurationMinutes = existingEvent.sleepDurationMinutes
                val newSleepDurationMinutes = payload.sleepDurationMin

                val delta = (newSleepDurationMinutes - previousSleepDurationMinutes)

                val oldDate = existingEvent.createdOn
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                val newDate = message.eventTime
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                if (oldDate == newDate) {
                    // Same day: only adjust the sleep minutes
                    val dailySummary = dailySleepSummaryRepository
                        .findByBabyIdAndDate(babyId, oldDate)
                        ?: error("Missing sleep summary for $babyId and $oldDate")

                    dailySummary.totalSleepMinutes += delta

                    dailySleepSummaryRepository.save(dailySummary)
                } else {
                    val oldSummary = dailySleepSummaryRepository
                        .findByBabyIdAndDate(babyId, oldDate)
                        ?: error("Missing sleep summary for $babyId and $oldDate")

                    oldSummary.totalSleepSessions--
                    oldSummary.totalSleepMinutes -= previousSleepDurationMinutes

                    dailySleepSummaryRepository.save(oldSummary)

                    // Add to the corrected date's summary
                    val newSummary = getSleepSummary(babyId, newDate)
                    newSummary.totalSleepSessions++
                    newSummary.totalSleepMinutes += newSleepDurationMinutes

                    dailySleepSummaryRepository.save(newSummary)
                }
                existingEvent.sleepDurationMinutes = newSleepDurationMinutes
                existingEvent.createdOn = message.eventTime

                sleepEventRepository.save(existingEvent)

                logSummaryUpdate(EventType.SLEEP, babyId)
            }

            OperationType.DELETE -> {

                val existingEvent = getSleepEventOrThrow(message)

                val eventDate = existingEvent.createdOn
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()

                val dailySummary = dailySleepSummaryRepository
                    .findByBabyIdAndDate(babyId, eventDate)
                    ?: error("Missing sleep summary for $babyId and $eventDate")

                dailySummary.totalSleepSessions--
                dailySummary.totalSleepMinutes -= existingEvent.sleepDurationMinutes

                dailySleepSummaryRepository.save(dailySummary)

                logDeleteMessage(EventType.SLEEP, message)

                sleepEventRepository.delete(existingEvent)

                logSummaryUpdate(EventType.SLEEP, babyId)
            }
        }
    }
}
