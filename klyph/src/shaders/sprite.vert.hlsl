// Sprite vertex shader: pulls one record per sprite from a storage buffer by SV_VertexID.
// Each draw covers one run of sprites; firstSprite is the run's first record. The draw always
// starts at vertex 0 because SDL_GPU does not promise that a draw's first vertex reaches
// SV_VertexID on every backend.
// Compiled by the compileShaders Gradle task (SDL_shadercross) into render/generated/Shaders.kt.
//
// SDL_GPU HLSL binding convention: vertex storage buffers in space0 (t registers),
// vertex uniform buffers in space1 (b registers).

struct Sprite {
    float4 posRot;   // x, y, rotation, unused
    float4 size;     // width, height, originX, originY
    float4 uv;       // u0, v0, u1, v1
    float4 color;
};

StructuredBuffer<Sprite> sprites : register(t0, space0);

cbuffer Projection : register(b0, space1) {
    float4x4 viewProjection; // bytes 0-63, pushed once per DrawSpace
};

cbuffer DrawRun : register(b1, space1) {
    uint firstSprite;        // bytes 0-3, pushed per run
    // Bytes 4-15 make the block 16 bytes long. Not a uint3, which Vulkan 1.0 wants at a multiple of 16.
    uint padding0;
    uint padding1;
    uint padding2;
};

struct Output {
    float4 position : SV_Position;
    float2 uv : TEXCOORD0;
    float4 color : TEXCOORD1;
};

Output main(uint vertexId : SV_VertexID) {
    uint runIndex = vertexId / 6;
    uint corner = vertexId - runIndex * 6;
    float2 unit = float2(
        float((0x1Au >> corner) & 1u),
        float((0x34u >> corner) & 1u)
    );
    Sprite s = sprites[firstSprite + runIndex];
    // size.zw is the origin: the point of the quad, as fractions of its size from its top-left
    // corner, that lands on (x, y) and that the rotation turns the quad about.
    float2 local = (unit - s.size.zw) * s.size.xy;
    float sn, c;
    sincos(s.posRot.z, sn, c);
    float2 world = float2(local.x * c - local.y * sn, local.x * sn + local.y * c) + s.posRot.xy;

    Output output;
    output.position = mul(viewProjection, float4(world, 0.0, 1.0));
    output.uv = lerp(s.uv.xy, s.uv.zw, unit);
    output.color = s.color;
    return output;
}
