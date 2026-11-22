package de.marcschuler.onyxserver.service;

import com.nimbusds.jose.jwk.OctetKeyPair;
import de.marcschuler.onyxserver.data.Group;
import de.marcschuler.onyxserver.data.User;
import de.marcschuler.onyxserver.data.UserBan;
import de.marcschuler.onyxserver.data.file.File;
import de.marcschuler.onyxserver.mapper.ServerMapper;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.websocket.WebSocketConnectionService;
import de.marcschuler.onyxserver.webclient.KickReason;
import de.marcschuler.onyxserver.webclient.messages.client.ClientChangeEvent;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserService {

    private final UserRepository userRepository;
    private final CryptoService cryptoService;
    private final GroupService groupService;
    private final WebSocketConnectionService webSocketConnectionService;

    private final ServerMapper serverMapper;

    public Optional<User> findById(String id) {
        return userRepository.findById(id);
    }

    public List<User> findAllById(Collection<String> ids) {
        return userRepository.findAllById(ids);
    }

    public List<User> all() {
        return userRepository.findAll();
    }

    public void save(User user) {
        userRepository.save(user);
    }

    public void setUserAvatar(User user, File f) {
        user.setAvatar(f);
        userRepository.save(user);
        webSocketConnectionService.sendToAll(
                new ClientChangeEvent(serverMapper.mapToDTO(user))
        );
    }


    /**
     * bans an user. if the user is currently online, the connection is closed
     *
     * @param user     the user to ban
     * @param message  the reason, shown to the user. may be null
     * @param duration how long the ban lasts, null for a permanent ban
     * @param bannedBy the user who issued the ban, null if banned by the system
     */
    public void ban(User user, @Nullable String message, @Nullable Duration duration, @Nullable User bannedBy) {
        log.info("Banning user {} {}", user.getId(), duration != null ? "for " + duration : "permanently");
        var now = Instant.now();
        var ban = new UserBan();
        ban.setReason(message);
        ban.setBannedAt(now);
        ban.setBannedUntil(duration != null ? now.plus(duration) : null);
        ban.setBannedBy(bannedBy);
        user.setBan(ban);
        save(user);
        var clientOpt = webSocketConnectionService.clientFromKeyId(user.getId());
        if (clientOpt.isPresent()) {
            log.info("Banned user is online - kicking user");
            message = message != null ? message : "Client was banned from the server";
            clientOpt.get().kick(KickReason.BANNED, message);
        }
    }


    /**
     * removes the ban of an user
     *
     * @param user the user to unban
     */
    public void unban(User user) {
        log.info("Unbanning user {}", user.getId());
        user.setBan(null);
        save(user);
        webSocketConnectionService.serverStateChanged(user.getId());
    }

    /**
     * Gives the user access to the server: users pending access see nothing
     */
    public void activate(User user) {
        log.info("Activating user {}", user.getId());
        user.setPendingAccess(false);
        save(user);
        webSocketConnectionService.serverStateChanged(user.getId());
    }

    /**
     * Adds the group to the user. The overwrites of the group can change what the user sees
     */
    public void addGroup(User user, Group group) {
        user.getGroups().add(group);
        save(user);
        webSocketConnectionService.serverStateChanged(user.getId());
    }

    /**
     * Removes the group from the user. The overwrites of the group can change what the user sees
     *
     * @throws IllegalStateException if the user is not in the group
     */
    public void removeGroup(User user, Group group) {
        if (!user.getGroups().remove(group))
            throw new IllegalStateException("User is not in group");
        save(user);
        webSocketConnectionService.serverStateChanged(user.getId());
    }


    public User registerUser(String username, OctetKeyPair publicKey) {
        var keyId = cryptoService.generateKeyId(publicKey);
        log.info("New user connected: {} ({})", keyId, username);
        var user = new User();
        user.setId(keyId);
        user.setUsername(username);
        user.setPublicKey(publicKey);
        user.setKnownSince(Instant.now());
        user.setPendingAccess(false);

        user.setGroups(new HashSet<>());

        userRepository.save(user);
        return user;
    }
}
