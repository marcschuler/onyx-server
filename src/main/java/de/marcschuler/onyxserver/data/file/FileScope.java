package de.marcschuler.onyxserver.data.file;

/**
 * What a {@link File} is attached to. A file is visible to exactly the users that can see what it is attached to,
 * see {@link de.marcschuler.onyxserver.service.FileAccessService}.
 * <p>
 * Uploaded files start {@link #UNATTACHED} and are attached once by their owner. After that the scope never changes:
 * the file can be used again within the same scope (e.g. posted again in the same chat), but never be moved to another one.
 * <p>
 * When adding a scope or referencing files from a new place, also update
 * {@link de.marcschuler.onyxserver.service.FileAccessService} and the unused files query in
 * {@link de.marcschuler.onyxserver.repository.FileRepository}.
 */
public enum FileScope {
    /**
     * Uploaded, but not attached yet. Only visible to the owner of the file
     */
    UNATTACHED,
    /**
     * Attached to a message in {@link File#getChat()}
     */
    CHAT,
    /**
     * Server icon or part of the server description
     */
    SERVER,
    /**
     * Avatar of a user
     */
    USER_AVATAR,
    /**
     * Icon of a group
     */
    GROUP_ICON;

    /**
     * @return true if files of this scope are server-managed resources that do not belong to any user
     */
    public boolean isServerOwned() {
        return this == SERVER || this == GROUP_ICON;
    }
}
