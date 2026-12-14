package com.aeromes.labor.control;
import com.aeromes.labor.domain.Worker;
import com.aeromes.labor.dto.WorkerCommand;
import com.aeromes.labor.mapper.WorkerMapper;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Objects;
@Service @RequiredArgsConstructor public class WorkerMaintenanceService {
    private final WorkerMapper workers;
    private final JdbcTemplate jdbc;
    @Transactional public Worker save(WorkerCommand cmd) {
        scope(cmd.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"worker:"+cmd.getEmpNo());
        jdbc.queryForList("select id from worker where emp_no=? for update",cmd.getEmpNo());
        Worker row=workers.selectOne(new QueryWrapper<Worker>().eq("emp_no",cmd.getEmpNo()));
        if(row!=null) {
            scope(row.getWorkshop());
            if(!Objects.equals(row.getWorkshop(),cmd.getWorkshop())||!Boolean.TRUE.equals(cmd.getOnDuty())) {
                Integer active=jdbc.queryForObject("select count(*) from assignment where emp_no=? and status<>'已取消' and plan_end>now() and deleted=0",Integer.class,cmd.getEmpNo());
                require(active==0,"存在未结束派工，不能转车间或设为离岗");
            }
        }
        if(cmd.getCertificate()!=null&&!cmd.getCertificate().isBlank())require(cmd.getCertificateValidUntil()!=null,"持证人员须填写证书有效期");
        if(row==null){row=new Worker();BeanUtils.copyProperties(cmd,row);row.setDeleted(0);workers.insert(row);}else {
            BeanUtils.copyProperties(cmd,row);workers.updateById(row);
            jdbc.update("update worker set certificate=?,certificate_valid_until=? where id=?",cmd.getCertificate(),cmd.getCertificateValidUntil(),row.getId());
        }
        jdbc.update("insert into worker_audit(emp_no,operator,action) values(?,?,?)",row.getEmpNo(),UserContext.getEmpName(),"维护技能、证书与在岗信息");return row;
    }
}
