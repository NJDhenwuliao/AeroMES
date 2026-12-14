package com.aeromes.board.job;

import com.aeromes.board.control.ReportGenerationAppService;
import com.aeromes.board.domain.ReportTemplate;
import com.aeromes.board.mapper.ReportTemplateMapper;
import com.aeromes.common.context.LoginUser;
import com.aeromes.common.context.UserContext;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 同一模板同一触发时刻只创建一次持久报表任务，取上一个完整业务周期。 */
@Component @RequiredArgsConstructor
public class ReportScheduleJob {
    private final ReportTemplateMapper templates;
    private final ReportGenerationAppService reports;
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;
    @Value("${aero.business-zone:Asia/Shanghai}") private String businessZone;

    @Scheduled(cron="0 * * * * *",zone="${aero.business-zone:Asia/Shanghai}")
    public void trigger() {
        ZonedDateTime fire=ZonedDateTime.now(ZoneId.of(businessZone)).truncatedTo(ChronoUnit.MINUTES);
        for(ReportTemplate template:templates.selectList(new QueryWrapper<ReportTemplate>().eq("enabled",true).isNotNull("cron_expr"))) {
            if(template.getCronExpr().isBlank())continue;
            try {
                CronExpression cron=CronExpression.parse(template.getCronExpr());
                if(!fire.equals(cron.next(fire.minusSeconds(1))))continue;
                new TransactionTemplate(transactionManager).executeWithoutResult(tx->{
                    int inserted=jdbc.update("insert into report_schedule_fire(tpl_code,fire_at) values(?,?) on conflict do nothing",template.getTplCode(),fire.toInstant().toString());
                    if(inserted==0)return;
                    LoginUser previous=UserContext.get();
                    try {
                        UserContext.set(new LoginUser(0L,"report-scheduler","SYSTEM","定时报表",List.of("INTERNAL"),null));
                        String range=previousPeriod(template.getPeriodType(),fire.toLocalDate());
                        String format=template.getFormats().split(",")[0].trim();
                        var instance=reports.generateReport(template.getTplCode(),range,format,null);
                        jdbc.update("update report_schedule_fire set instance_no=? where tpl_code=? and fire_at=?",instance.getInstanceNo(),template.getTplCode(),fire.toInstant().toString());
                    }finally {UserContext.set(previous);}
                });
            }catch(Exception failure) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("模板 {} 定时生成失败：{}",template.getTplCode(),failure.getMessage());
            }
        }
    }
    private String previousPeriod(String type,LocalDate today) {
        if("月".equals(type))return YearMonth.from(today).minusMonths(1).toString();
        if("周".equals(type)) {
            LocalDate end=today.with(java.time.temporal.TemporalAdjusters.previous(DayOfWeek.SUNDAY));
            return end.minusDays(6)+"~"+end;
        }
        return today.minusDays(1).toString();
    }
}
