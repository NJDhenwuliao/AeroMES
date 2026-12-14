package com.aeromes.board.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.board.domain.BoardItem;
import org.apache.ibatis.annotations.Mapper;
@Mapper
public interface BoardItemMapper extends BaseMapper<BoardItem> {}
