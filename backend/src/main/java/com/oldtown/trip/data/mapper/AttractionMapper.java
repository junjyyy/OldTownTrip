package com.oldtown.trip.data.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oldtown.trip.data.entity.Attraction;
import org.apache.ibatis.annotations.Mapper;

/** Attraction 的 MyBatis-Plus Mapper。 */
@Mapper
public interface AttractionMapper extends BaseMapper<Attraction> {
}
