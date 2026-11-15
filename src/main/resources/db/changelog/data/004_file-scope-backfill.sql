-- Attaches existing files to what references them (changeSet 004-file-scope-backfill), see FileScope.
-- A file referenced from several places gets the widest scope: the later statements win.

-- files in messages belong to the chat of the message
UPDATE FILE F SET SCOPE = 'CHAT', CHAT_ID = (
    SELECT M.CHAT_ID FROM FILE_MESSAGE_CONTENT FMC
    JOIN MESSAGE_CONTENT MC ON MC.CONTENT_ID = FMC.ID
    JOIN MESSAGE M ON M.ID = MC.MESSAGE_ID
    WHERE FMC.FILE_ID = F.ID
    FETCH FIRST 1 ROW ONLY)
WHERE EXISTS (
    SELECT 1 FROM FILE_MESSAGE_CONTENT FMC
    JOIN MESSAGE_CONTENT MC ON MC.CONTENT_ID = FMC.ID
    WHERE FMC.FILE_ID = F.ID);

-- server icon and files in the server description, server-managed files do not belong to any user
UPDATE FILE SET SCOPE = 'SERVER', CHAT_ID = NULL, OWNER_ID = NULL
WHERE ID IN (SELECT ICON_ID FROM SERVER)
   OR ID IN (SELECT FMC.FILE_ID FROM FILE_MESSAGE_CONTENT FMC
             JOIN SERVER_DESCRIPTION SD ON SD.DESCRIPTION_ID = FMC.ID);

UPDATE FILE SET SCOPE = 'GROUP_ICON', CHAT_ID = NULL, OWNER_ID = NULL
WHERE ID IN (SELECT ICON_ID FROM SERVER_GROUP);

UPDATE FILE SET SCOPE = 'USER_AVATAR', CHAT_ID = NULL
WHERE ID IN (SELECT AVATAR_ID FROM SERVER_USERS);
