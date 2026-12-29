package com.jfile.security;

/**
 * 当前请求的主体：主机（localhost 回环）拥有最高权限且不可撤销；
 * 普通设备只有主机授予的权限；auth 关闭时是受信网络访客，
 * 可删文件但不能改设置、不能管理设备。
 */
public record RequestPrincipal(
        boolean hostAdmin,
        String deviceId,
        String deviceName,
        boolean canDeleteAll,
        boolean canConfigure
) {
    public static RequestPrincipal host() {
        return new RequestPrincipal(true, null, "本机", true, true);
    }

    public static RequestPrincipal authDisabledGuest() {
        return new RequestPrincipal(false, null, "访客设备", true, false);
    }

    /** 能否删除某个条目：主机 / 有 can_delete_all / 条目是自己传的。 */
    public boolean canDelete(String ownerDeviceId) {
        return hostAdmin || canDeleteAll
                || (deviceId != null && deviceId.equals(ownerDeviceId));
    }
}
