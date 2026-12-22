package com.yajing.service;

import com.yajing.dto.ApiResult;
import com.yajing.dto.CollectSyncData;
import com.yajing.dto.CollectSyncRequest;

public interface CollectSyncService {

    ApiResult<CollectSyncData> addSync(CollectSyncRequest request);
}
