package badamoyeo_api.upload.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ImageUsageMapper {
	boolean isImageInUse(@Param("storedPath") String storedPath);
}
