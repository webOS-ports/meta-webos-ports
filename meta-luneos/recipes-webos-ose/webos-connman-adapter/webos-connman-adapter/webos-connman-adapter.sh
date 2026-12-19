#!/bin/sh
# Copyright (c) 2021-2025 LG Electronics, Inc.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
# SPDX-License-Identifier: Apache-2.0

# To provide enough time for inbuilt adapter to be configured

# first, if the cdc_ether isn't built as a module, there's nothing to do
if ! zgrep -qs CONFIG_USB_NET_CDCETHER=m /proc/config.gz; then
    exit 0
fi

if ! grep -qs qemu /etc/hostname ; then
    sleep 5
    # This runs as the service's ExecStartPost, so a non-zero exit here makes
    # systemd kill webos-connman-adapter and restart it, every 5 s, for ever.
    # On GKI devices the module is loaded from the vendor's set and the rootfs
    # has no /lib/modules/<kver>, so modprobe fails with "not found" for a
    # module that is already in (panther, 8 Dec 2026). A missing cdc_ether
    # only costs USB Ethernet adapters, never the connection manager.
    [ -d /sys/module/cdc_ether ] && exit 0
    /sbin/modprobe cdc_ether || echo "cdc_ether not available, USB Ethernet adapters will not work" >&2
fi
exit 0
