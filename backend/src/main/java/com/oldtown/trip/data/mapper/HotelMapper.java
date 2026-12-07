package com.oldtown.trip.data.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oldtown.trip.data.entity.Hotel;
import org.apache.ibatis.annotations.Mapper;

/** Hotel 的 MyBatis-Plus Mapper。 */
@Mapper
public interface HotelMapper extends BaseMapper<Hotel> {
}
