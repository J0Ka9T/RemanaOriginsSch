#version 150

// Held mesh weapon drawn from a GPU-resident vertex buffer: the vertices never change, so the CPU sends only
// the hand pose (PoseMat/NormalMat) and the holder's light. Lighting and fog match rendertype_item_entity_translucent_cull.
#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 PoseMat;
uniform mat3 NormalMat;
uniform ivec2 LightUV;
uniform int FogShape;

uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    vec4 p = PoseMat * vec4(Position, 1.0);
    gl_Position = ProjMat * ModelViewMat * p;

    vertexDistance = fog_distance(p.xyz, FogShape);
    vec3 n = normalize(NormalMat * Normal);
    // baked UV2 carries the emissive (full-bright) faces; take the brighter of it and the holder's light
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, n, Color) * texelFetch(Sampler2, max(UV2, LightUV) / 16, 0);
    texCoord0 = UV0;
}
