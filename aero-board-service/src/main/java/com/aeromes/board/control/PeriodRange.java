package com.aeromes.board.control;
import java.time.*;
import static com.aeromes.common.util.Rules.*;
public record PeriodRange(LocalDate from,LocalDate to) {
    public static PeriodRange parse(String value) {
        if(value==null||value.isBlank())value=YearMonth.now().toString();
        try {
            if(value.matches("\\d{4}-\\d{2}")){YearMonth m=YearMonth.parse(value);return new PeriodRange(m.atDay(1),m.atEndOfMonth());}
            if(value.contains("~")){String[] parts=value.split("~");LocalDate a=LocalDate.parse(parts[0].trim()),b=LocalDate.parse(parts[1].trim());require(!b.isBefore(a)&&!b.isAfter(a.plusYears(2)),"统计区间须有序且不超过两年");return new PeriodRange(a,b);}
            LocalDate day=LocalDate.parse(value);return new PeriodRange(day,day);
        }catch(java.time.DateTimeException|ArrayIndexOutOfBoundsException e){throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.PARAM_INVALID,"区间格式应为 YYYY-MM、YYYY-MM-DD 或起日~止日");}
    }
    public boolean contains(Object value) {if(value==null)return false;String raw=value.toString();LocalDate date=LocalDate.parse(raw.substring(0,10));return !date.isBefore(from)&&!date.isAfter(to);}
}
