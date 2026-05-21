package com.cloud.hypervisor.xenserver.resource.wrapper.xenbase;

import java.util.Set;

import com.cloud.agent.api.PrepareUnmanageVMInstanceAnswer;
import com.cloud.agent.api.PrepareUnmanageVMInstanceCommand;
import com.cloud.hypervisor.xenserver.resource.CitrixResourceBase;
import com.cloud.resource.CommandWrapper;
import com.cloud.resource.ResourceWrapper;
import com.xensource.xenapi.Connection;
import com.xensource.xenapi.VM;

@ResourceWrapper(handles = PrepareUnmanageVMInstanceCommand.class)
public final class CitrixPrepareUnmanageVMInstanceCommandWrapper
        extends CommandWrapper<PrepareUnmanageVMInstanceCommand, PrepareUnmanageVMInstanceAnswer, CitrixResourceBase> {

    @Override
    public PrepareUnmanageVMInstanceAnswer execute(PrepareUnmanageVMInstanceCommand command, CitrixResourceBase citrixResourceBase) {
        final String vmName = command.getInstanceName();
        logger.debug(String.format("Verify if XenServer instance: [%s] is available before unmanaging VM.", vmName));
        try {
            final Connection conn = citrixResourceBase.getConnection();
            final Set<VM> vms = VM.getByNameLabel(conn, vmName);
            if (vms == null || vms.isEmpty()) {
                return new PrepareUnmanageVMInstanceAnswer(command, false,
                        String.format("Cannot find VM with name [%s] in XenServer host.", vmName));
            }
        } catch (Exception e) {
            logger.error("PrepareUnmanageVMInstanceCommand failed: " + e.getMessage(), e);
            return new PrepareUnmanageVMInstanceAnswer(command, false, "Error: " + e.getMessage());
        }
        return new PrepareUnmanageVMInstanceAnswer(command, true, "OK");
    }
}
