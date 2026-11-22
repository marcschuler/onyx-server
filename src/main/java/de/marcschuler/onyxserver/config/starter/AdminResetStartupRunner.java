package de.marcschuler.onyxserver.config.starter;

import de.marcschuler.onyxserver.Util;
import de.marcschuler.onyxserver.data.permission.Permission;
import de.marcschuler.onyxserver.data.permission.PermissionScope;
import de.marcschuler.onyxserver.data.permission.PermissionSubject;
import de.marcschuler.onyxserver.dto.GroupCreateDTO;
import de.marcschuler.onyxserver.dto.data.InviteDTO;
import de.marcschuler.onyxserver.dto.data.PermissionOverwriteDTO;
import de.marcschuler.onyxserver.dto.data.SimpleGroupDTO;
import de.marcschuler.onyxserver.service.GroupService;
import de.marcschuler.onyxserver.service.InviteService;
import de.marcschuler.onyxserver.service.PermissionOverwriteService;
import de.marcschuler.onyxserver.service.ServerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
@Slf4j
public class AdminResetStartupRunner implements CommandLineRunner {

    private static final String OPTION_EMERGENCY_GRANT_ADMIN_POWER = "emergency-grant-admin-power";

    private final ServerService serverService;
    private final GroupService groupService;
    private final InviteService inviteService;
    private final PermissionOverwriteService permissionOverwriteService;

    @Override
    public void run(String... args) throws Exception {
        log.debug("Command line is {}", Arrays.toString(args));
        var options = new Options();
        options.addOption(Option.builder()
                .longOpt(OPTION_EMERGENCY_GRANT_ADMIN_POWER)
                .hasArg(false)
                .desc("Creates an emergency administrator group you can use to regain access to the server")
                .get());

        var parser = new DefaultParser();
        var line = parser.parse(options, args, false);

        if (line.hasOption(OPTION_EMERGENCY_GRANT_ADMIN_POWER)) {
            log.info("Creating an emergency admin group to recover your admin rights");

            var groupDto = new GroupCreateDTO();
            groupDto.setName("Admin (Emergency Grant " + LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + ")");
            groupDto.setDescription("Emergency administrator group to regain access to the server");
            groupDto.setLabeled(true);
            groupDto.setDefaultForNewUsers(false);
            var group = groupService.create(groupDto);
            var server = serverService.defaultServer();
            server.getGroups().add(group);
            serverService.save(server);

            var overwrite = new PermissionOverwriteDTO();
            overwrite.setScope(PermissionScope.SERVER);
            overwrite.setSubject(PermissionSubject.GROUP);
            overwrite.setGroupId(group.getId());
            overwrite.setAllow(Set.of(Permission.ADMINISTRATOR));
            permissionOverwriteService.create(server, overwrite);


            var adminSimpleDTO = new SimpleGroupDTO();
            adminSimpleDTO.setId(group.getId());
            var inviteDto = new InviteDTO();
            inviteDto.setCode(Util.randomCode(16));
            inviteDto.setTitle("Emergency Admin Group");
            inviteDto.setUsages(1);
            inviteDto.setEndDate(LocalDateTime.now().plusDays(14));
            inviteDto.setGroups(List.of(adminSimpleDTO));

            var invite = inviteService.create(inviteDto, server);

            server.setInvites(List.of(invite));
            log.info(" ---------- START RECOVERY CODE ----------");
            log.info("Your recovery code is: {}", invite.getCode());
            log.info("Enter it in your app. Do not share it with anyone");
            log.info(" ---------- END RECOVERY CODE ----------");
        }
    }
}
