package com.titandev.runtime.data.local;

import androidx.room.TypeConverter;

import com.titandev.runtime.domain.EtaEstimateSource;
import com.titandev.runtime.domain.HaltReason;
import com.titandev.runtime.domain.JourneyOutcome;
import com.titandev.runtime.domain.JourneyStatus;
import com.titandev.runtime.domain.Operator;
import com.titandev.runtime.domain.ServiceClass;
import com.titandev.runtime.domain.StopType;

/**
 * Room type converters for domain enums.
 */
public final class RoomConverters {

    @TypeConverter
    public static String fromOperator(Operator value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static Operator toOperator(String value) {
        return value != null ? Operator.valueOf(value) : null;
    }

    @TypeConverter
    public static String fromServiceClass(ServiceClass value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static ServiceClass toServiceClass(String value) {
        return value != null ? ServiceClass.valueOf(value) : null;
    }

    @TypeConverter
    public static String fromStopType(StopType value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static StopType toStopType(String value) {
        return value != null ? StopType.valueOf(value) : null;
    }

    @TypeConverter
    public static String fromHaltReason(HaltReason value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static HaltReason toHaltReason(String value) {
        if (value == null) {
            return null;
        }
        try {
            return HaltReason.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return HaltReason.NONE;
        }
    }

    @TypeConverter
    public static String fromJourneyStatus(JourneyStatus value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static JourneyStatus toJourneyStatus(String value) {
        if (value == null) {
            return null;
        }
        try {
            return JourneyStatus.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return JourneyStatus.INTERRUPTED;
        }
    }

    @TypeConverter
    public static String fromJourneyOutcome(JourneyOutcome value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static JourneyOutcome toJourneyOutcome(String value) {
        if (value == null) {
            return JourneyOutcome.DESTINATION_REACHED;
        }
        try {
            return JourneyOutcome.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return JourneyOutcome.DESTINATION_REACHED;
        }
    }

    @TypeConverter
    public static String fromEtaEstimateSource(EtaEstimateSource value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    public static EtaEstimateSource toEtaEstimateSource(String value) {
        if (value == null) {
            return EtaEstimateSource.UNAVAILABLE;
        }
        try {
            return EtaEstimateSource.valueOf(value);
        } catch (IllegalArgumentException ignored) {
            return EtaEstimateSource.UNAVAILABLE;
        }
    }
}
