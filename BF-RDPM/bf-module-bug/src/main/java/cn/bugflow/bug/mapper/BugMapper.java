package cn.bugflow.bug.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import cn.bugflow.bug.entity.Bug;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BugMapper extends BaseMapper<Bug> {
}
