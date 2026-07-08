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
            // VM.getByNameLabel also returns templates and snapshots — verify at least one is a real instance
            for (VM vm : vms) {
                final VM.Record vmRec = vm.getRecord(conn);
                if (!vmRec.isATemplate && !vmRec.isASnapshot && !vmRec.isControlDomain) {
                    return new PrepareUnmanageVMInstanceAnswer(command, true, "OK");
                }
            }
            return new PrepareUnmanageVMInstanceAnswer(command, false,
                    String.format("Cannot find VM with name [%s] in XenServer host.", vmName));
        } catch (Exception e) {
            logger.error("PrepareUnmanageVMInstanceCommand failed: " + e.getMessage(), e);
            return new PrepareUnmanageVMInstanceAnswer(command, false, "Error: " + e.getMessage());
        }
    }
}
