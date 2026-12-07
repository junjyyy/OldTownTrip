package com.oldtown.trip.data.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oldtown.trip.data.entity.Restaurant;
import org.apache.ibatis.annotations.Mapper;

/** Restaurant 的 MyBatis-Plus Mapper。 */
@Mapper
public interface RestaurantMapper extends BaseMapper<Restaurant> {
}
