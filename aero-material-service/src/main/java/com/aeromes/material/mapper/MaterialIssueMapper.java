package com.aeromes.material.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.material.domain.MaterialIssue;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MaterialIssueMapper extends BaseMapper<MaterialIssue> {
    @Select("SELECT * FROM material_issue WHERE issue_no = #{issueNo} AND deleted = 0 FOR UPDATE")
    MaterialIssue lockByIssueNo(@Param("issueNo") String issueNo);
}
