// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.

package com.cloud.hypervisor.xenserver.resource.wrapper.xenbase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.vm.UnmanagedInstanceTO;

import com.cloud.agent.api.GetUnmanagedInstancesAnswer;
import com.cloud.agent.api.GetUnmanagedInstancesCommand;
import com.cloud.hypervisor.Hypervisor;
import com.cloud.hypervisor.xenserver.resource.CitrixResourceBase;
import com.cloud.resource.CommandWrapper;
import com.cloud.resource.ResourceWrapper;
import com.xensource.xenapi.Connection;
import com.xensource.xenapi.Network;
import com.xensource.xenapi.PIF;
import com.xensource.xenapi.SR;
import com.xensource.xenapi.Types;
import com.xensource.xenapi.VBD;
import com.xensource.xenapi.VDI;
import com.xensource.xenapi.VIF;
import com.xensource.xenapi.VLAN;
import com.xensource.xenapi.VM;

@ResourceWrapper(handles = GetUnmanagedInstancesCommand.class)
public final class CitrixGetUnmanagedInstancesCommandWrapper
        extends CommandWrapper<GetUnmanagedInstancesCommand, GetUnmanagedInstancesAnswer, CitrixResourceBase> {

    @Override
    public GetUnmanagedInstancesAnswer execute(GetUnmanagedInstancesCommand command, CitrixResourceBase citrixResourceBase) {
        final Connection conn = citrixResourceBase.getConnection();
        final HashMap<String, UnmanagedInstanceTO> unmanagedInstances = new HashMap<>();
        try {
            final String filterName = command.getInstanceName();
            for (Map.Entry<VM, VM.Record> entry : VM.getAllRecords(conn).entrySet()) {
                final VM.Record vmRec = entry.getValue();
                if (vmRec.isATemplate || vmRec.isControlDomain || vmRec.isASnapshot) {
                    continue;
                }
                final String vmName = vmRec.nameLabel;
                // Skip CloudStack-managed VMs (pattern: i-NNN-..., v-NNN-..., s-NNN-...)
                if (vmName.matches("^[ivs]-\\d+-.+") || command.hasManagedInstance(vmName)) {
                    continue;
                }
                if (filterName != null && !filterName.isEmpty() && !vmName.equals(filterName)) {
                    continue;
                }
                unmanagedInstances.put(vmName, buildUnmanagedInstanceTO(conn, vmRec, citrixResourceBase));
            }
        } catch (Exception e) {
            logger.error("Error listing unmanaged instances on XenServer host", e);
            return new GetUnmanagedInstancesAnswer(command, e.getMessage());
        }
        return new GetUnmanagedInstancesAnswer(command, "OK", unmanagedInstances);
    }

    private UnmanagedInstanceTO buildUnmanagedInstanceTO(Connection conn, VM.Record vmRec,
            CitrixResourceBase citrixResourceBase) throws Exception {
        final UnmanagedInstanceTO instance = new UnmanagedInstanceTO();
        instance.setName(vmRec.nameLabel);
        instance.setPath(vmRec.uuid);
        instance.setHypervisorType(Hypervisor.HypervisorType.XenServer.toString());
        instance.setHostName(citrixResourceBase.getHost().getIp());
        instance.setClusterName(citrixResourceBase._cluster);
        instance.setCpuCores((int) vmRec.VCPUsAtStartup);
        instance.setMemory((int) (vmRec.memoryStaticMax / (1024 * 1024)));

        switch (vmRec.powerState) {
            case RUNNING:
                instance.setPowerState(UnmanagedInstanceTO.PowerState.PowerOn);
                break;
            default:
                instance.setPowerState(UnmanagedInstanceTO.PowerState.PowerOff);
        }

        final Map<String, String> platform = vmRec.platform != null ? vmRec.platform : new java.util.HashMap<>();
        final String firmware = platform.getOrDefault("firmware", "bios");
        if ("uefi".equalsIgnoreCase(firmware)) {
            instance.setBootType("UEFI");
            instance.setBootMode("true".equalsIgnoreCase(
                    platform.getOrDefault("secureboot", "false")) ? "SECURE" : "LEGACY");
        } else {
            instance.setBootType("BIOS");
        }

        instance.setDisks(buildDisks(conn, vmRec));
        instance.setNics(buildNics(conn, vmRec));
        return instance;
    }

    private List<UnmanagedInstanceTO.Disk> buildDisks(Connection conn, VM.Record vmRec) throws Exception {
        final List<UnmanagedInstanceTO.Disk> disks = new ArrayList<>();
        for (VBD vbd : vmRec.VBDs) {
            final VBD.Record vbdr = vbd.getRecord(conn);
            // Skip non-disk VBDs (CDROMs, empty slots)
            if (!Types.VbdType.DISK.equals(vbdr.type) || vbdr.empty) {
                continue;
            }
            final VDI.Record vdir = vbdr.VDI.getRecord(conn);
            final SR.Record srRec = vdir.SR.getRecord(conn);

            final UnmanagedInstanceTO.Disk disk = new UnmanagedInstanceTO.Disk();
            disk.setDiskId(vbdr.userdevice);
            disk.setLabel(vdir.nameLabel);
            disk.setCapacity(vdir.virtualSize);
            disk.setFileBaseName(vdir.uuid);
            disk.setController("xvd");
            disk.setControllerUnit(0);
            try {
                disk.setPosition(Integer.parseInt(vbdr.userdevice));
            } catch (NumberFormatException e) {
                logger.warn(String.format("Non-numeric userdevice '%s' for VDI %s, defaulting position to 0", vbdr.userdevice, vdir.uuid));
                disk.setPosition(0);
            }
            disk.setDatastoreName(srRec.uuid);
            disks.add(disk);
        }
        return disks;
    }

    private List<UnmanagedInstanceTO.Nic> buildNics(Connection conn, VM.Record vmRec) throws Exception {
        final List<UnmanagedInstanceTO.Nic> nics = new ArrayList<>();
        for (VIF vif : vmRec.VIFs) {
            final VIF.Record vifr = vif.getRecord(conn);
            final Network.Record nwr = vifr.network.getRecord(conn);

            final UnmanagedInstanceTO.Nic nic = new UnmanagedInstanceTO.Nic();
            nic.setNicId(vifr.device);
            nic.setMacAddress(vifr.MAC);
            nic.setNetwork(nwr.nameLabel);
            nic.setAdapterType("XenServer");

            // VLAN: VLANMasterOf is non-null on VLAN-tagged PIFs (verified XenServer56Resource.java:53)
            for (PIF pif : nwr.PIFs) {
                final PIF.Record pifr = pif.getRecord(conn);
                final VLAN vlanObj = pifr.VLANMasterOf;
                if (vlanObj != null) {
                    final String tag = pifr.VLAN.toString();
                    if (!"-1".equals(tag)) {
                        nic.setVlan(Integer.parseInt(tag));
                    }
                    break;
                }
            }
            nics.add(nic);
        }
        return nics;
    }
}
