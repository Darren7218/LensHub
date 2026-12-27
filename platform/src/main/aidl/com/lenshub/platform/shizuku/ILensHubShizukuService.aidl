package com.lenshub.platform.shizuku;

interface ILensHubShizukuService {
    String installApkFromFd(in ParcelFileDescriptor fd, long sizeBytes, String installerPkg) = 1;
    void destroy() = 16777114;
}
