package com.vendora.image.service;

import com.vendora.image.model.ImageKind;
import java.util.Set;

// vendora/{env}/{public|private}/{companyId}/{logo|products|slips}
public final class ImageFolders {

    private static final Set<String> ENVS = Set.of("dev", "sit", "prod");

    private ImageFolders() {}

    public static String of(String env, ImageKind kind, long companyId) {
        if (!ENVS.contains(env)) {
            throw new IllegalArgumentException("Unknown image env: " + env);
        }
        return "vendora/" + env + "/" + kind.visibility() + "/" + companyId + "/" + kind.folder();
    }
}
