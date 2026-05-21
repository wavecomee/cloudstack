package com.cloud.hypervisor.xenserver.resource.wrapper.xenbase;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.cloudstack.storage.volume.VolumeOnStorageTO;

import com.cloud.agent.api.Answer;
import com.cloud.agent.api.GetVolumesOnStorageAnswer;
import com.cloud.agent.api.GetVolumesOnStorageCommand;
import com.cloud.hypervisor.Hypervisor;
import com.cloud.hypervisor.xenserver.resource.CitrixResourceBase;
import com.cloud.resource.CommandWrapper;
import com.cloud.resource.ResourceWrapper;
import com.xensource.xenapi.Connection;
import com.xensource.xenapi.SR;
import com.xensource.xenapi.Types;
import com.xensource.xenapi.VBD;
import com.xensource.xenapi.VDI;

@ResourceWrapper(handles = GetVolumesOnStorageCommand.class)
public final class CitrixGetVolumesOnStorageCommandWrapper
        extends CommandWrapper<GetVolumesOnStorageCommand, Answer, CitrixResourceBase> {

    @Override
    public Answer execute(GetVolumesOnStorageCommand command, CitrixResourceBase citrixResourceBase) {
        final Connection conn = citrixResourceBase.getConnection();
        final String poolUuid = command.getPool().getUuid();
        final String filterPath = command.getVolumePath();
        final String keyword = command.getKeyword();
        try {
            SR sr = null;
            for (Map.Entry<SR, SR.Record> entry : SR.getAllRecords(conn).entrySet()) {
                if (poolUuid.equals(entry.getValue().uuid)) {
                    sr = entry.getKey();
                    break;
                }
            }
            if (sr == null) {
                return new GetVolumesOnStorageAnswer(command, false, "SR with UUID " + poolUuid + " not found on this host");
            }
            sr.scan(conn);

            final List<VolumeOnStorageTO> volumes = new ArrayList<>();
            for (VDI vdi : sr.getVDIs(conn)) {
                final VDI.Record vdir = vdi.getRecord(conn);
                if (Types.VdiType.USER != vdir.type) {
                    continue;
                }
                if (filterPath != null && !filterPath.isEmpty() && !vdir.uuid.equals(filterPath)) {
                    continue;
                }
                if (keyword != null && !keyword.isEmpty()
                        && !vdir.nameLabel.toLowerCase().contains(keyword.toLowerCase())) {
                    continue;
                }

                boolean locked = false;
                for (VBD vbd : vdi.getVBDs(conn)) {
                    if (vbd.getRecord(conn).currentlyAttached) {
                        locked = true;
                        break;
                    }
                }

                final VolumeOnStorageTO vol = new VolumeOnStorageTO(
                        Hypervisor.HypervisorType.XenServer,
                        vdir.uuid,
                        vdir.nameLabel,
                        vdir.uuid,
                        "VHD",
                        vdi.getPhysicalUtilisation(conn),
                        vdir.virtualSize
                );
                vol.addDetail(VolumeOnStorageTO.Detail.IS_LOCKED, String.valueOf(locked));
                volumes.add(vol);
            }
            return new GetVolumesOnStorageAnswer(command, volumes);
        } catch (Exception e) {
            logger.error("Error listing VDIs on SR " + poolUuid, e);
            return new GetVolumesOnStorageAnswer(command, false, e.getMessage());
        }
    }
}
