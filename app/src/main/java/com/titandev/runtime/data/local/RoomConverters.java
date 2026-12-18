package com.titandev.runtime.data.local;

import androidx.room.TypeConverter;

import com.titandev.runtime.domain.HaltReason;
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
        return value != null ? HaltReason.valueOf(value) : null;
    }
}
