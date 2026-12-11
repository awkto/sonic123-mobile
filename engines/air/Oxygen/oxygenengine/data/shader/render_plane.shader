
## ----- Shared -------------------------------------------------------------------

// Needed for isamplerBuffer
#version 140

precision highp float;
precision highp int;



## ----- Vertex -------------------------------------------------------------------

in vec2 position;
out vec2 LocalOffset;

uniform ivec4 ActiveRect;
uniform ivec2 GameResolution;

void main()
{
	ivec2 screenPosition;
	screenPosition.x = ActiveRect.x + int(position.x * float(ActiveRect.z) + 0.5);
	screenPosition.y = ActiveRect.y + int(position.y * float(ActiveRect.w) + 0.5);

	LocalOffset.x = float(screenPosition.x);
	LocalOffset.y = float(screenPosition.y);

	gl_Position.x = float(screenPosition.x) / float(GameResolution.x) * 2.0 - 1.0;
	gl_Position.y = float(screenPosition.y) / float(GameResolution.y) * 2.0 - 1.0;
	gl_Position.z = 0.5;	// Has an effect only if depth write is enabled (it is for the priority plane, i.e. when PriorityFlag == 1)
	gl_Position.w = 1.0;
}



## ----- Fragment -----------------------------------------------------------------

in vec2 LocalOffset;
out vec4 FragColor;

#ifdef USE_BUFFER_TEXTURES
	uniform isamplerBuffer IndexTexture;
	uniform isamplerBuffer PatternCacheTexture;
#else
	uniform sampler2D IndexTexture;
	uniform sampler2D PatternCacheTexture;
#endif

uniform sampler2D PaletteTexture;
uniform float PaletteOffset;
uniform ivec4 PlayfieldSize;
uniform int PriorityFlag;		// 0 or 1

// sonic123 zoom spike: x = margin above the game window (0 = off), y = game window height, z = mode (1 = margins from the margin plane,
// 2 = scaled up to fill the taller screen, 3 = only moved down by the margin, 4 = margins from the margin plane, background from the layout), w = game screen width
uniform ivec4 ZoomInfo;
#ifdef USE_BUFFER_TEXTURES
	uniform isamplerBuffer MarginIndexTexture;
#else
	uniform sampler2D MarginIndexTexture;
#endif

#ifdef HORIZONTAL_SCROLLING
	#ifdef USE_BUFFER_TEXTURES
		uniform isamplerBuffer HScrollOffsetsTexture;
	#else
		uniform sampler2D HScrollOffsetsTexture;
	#endif
#else
	uniform int ScrollOffsetX;
#endif

#ifdef VERTICAL_SCROLLING
	#ifdef USE_BUFFER_TEXTURES
		uniform isamplerBuffer VScrollOffsetsTexture;
	#else
		uniform sampler2D VScrollOffsetsTexture;
	#endif
	uniform int VScrollOffsetBias;
#else
	uniform int ScrollOffsetY;
#endif


vec4 getPaletteColor(int paletteIndex, float paletteOffsetY)
{
#ifdef GL_ES
	int paletteY = paletteIndex / 256;
	int paletteX = paletteIndex - paletteY * 256;
#else
	int paletteX = paletteIndex & 0xff;
	int paletteY = paletteIndex >> 8;
#endif
	vec2 samplePosition = vec2((float(paletteX) + 0.5) / 256.0, (float(paletteY) + 0.5) / 4.0 + paletteOffsetY);
	return texture(PaletteTexture, samplePosition);
}


void main()
{
	int ix = int(LocalOffset.x);
	int iy = int(LocalOffset.y);

	// sonic123 zoom spike: game space coordinates of this pixel (gy: line in the game's picture, may be outside 0 .. window height)
	int gy = iy;
	int lineY = iy;
	bool inMargin = false;
	ivec4 pf = PlayfieldSize;
	if (ZoomInfo.z != 0)
	{
		if (ZoomInfo.z == 2)
		{
			float s = float(ZoomInfo.y) / float(ZoomInfo.y + 2 * ZoomInfo.x);
			int cx = ZoomInfo.w / 2;
			ix = cx + int(floor((float(ix - cx) + 0.5) * s));
			gy = int(floor((float(iy) + 0.5) * s));
		}
		else
		{
			gy = iy - ZoomInfo.x;
			if (gy < 0 || gy >= ZoomInfo.y)
			{
				if (ZoomInfo.z == 1 || ZoomInfo.z == 4)
				{
					inMargin = true;
					pf = ivec4(512, 512, 64, 64);
				}
				else
				{
					discard;
				}
			}
		}
		lineY = max(0, min(gy, ZoomInfo.y - 1));
	}

#ifdef HORIZONTAL_SCROLLING
	#ifdef USE_BUFFER_TEXTURES
		int scrollOffsetLookupX = texelFetch(HScrollOffsetsTexture, lineY).x;
	#else
		vec2 texelScrollX = texture(HScrollOffsetsTexture, vec2((float(lineY) + 0.5) / 256.0, 0.5)).ra;
		int scrollOffsetLookupXH = int(mod(texelScrollX.y * 256.0, 16.0));
		int scrollOffsetLookupXL = int(texelScrollX.x * 256.0);
		int scrollOffsetLookupX = scrollOffsetLookupXL + scrollOffsetLookupXH * 256;
	#endif
#else
	int scrollOffsetLookupX = ScrollOffsetX;
#endif

#ifdef VERTICAL_SCROLLING
	int vx = ix - VScrollOffsetBias;
	#ifdef GL_ES
		vx = int((vx - int(vx / 0x200) * 0x200) / 0x10);
	#else
		vx = (vx & 0x1f0) >> 4;
	#endif
	#ifdef USE_BUFFER_TEXTURES
		int scrollOffsetLookupY = texelFetch(VScrollOffsetsTexture, vx).x;
	#else
		vec2 texelScrollY = texture(VScrollOffsetsTexture, vec2((float(vx) + 0.5) / 32.0, 0.5)).ra;
		int scrollOffsetLookupYH = int(mod(texelScrollY.y * 256.0, 16.0));
		int scrollOffsetLookupYL = int(texelScrollY.x * 256.0);
		int scrollOffsetLookupY = scrollOffsetLookupYL + scrollOffsetLookupYH * 256;
	#endif
#else
	int scrollOffsetLookupY = ScrollOffsetY;
#endif

	ix += scrollOffsetLookupX;
	iy = gy + scrollOffsetLookupY;
#ifdef GL_ES
	ix = ix - int(ix / 0x1000) * 0x1000;
	iy = iy - int(iy / pf.y) * pf.y;
#else
	ix = ix & 0x0fff;
	iy = iy & (pf.y - 1);
#endif

#ifdef NOREPEAT_SCROLLOFFSETS
	if (ix >= pf.x)
		discard;
#else
	#ifdef GL_ES
		ix -= int(ix / pf.x) * pf.x;
	#else
		ix &= (pf.x - 1);
	#endif
#endif

	int patternX = int(ix / 8);
	int patternY = int(iy / 8);
	int localX = ix - patternX * 8;
	int localY = iy - patternY * 8;

#ifdef USE_BUFFER_TEXTURES
	int patternIndex;
	if (inMargin)
		patternIndex = texelFetch(MarginIndexTexture, patternX + patternY * pf.z).x;
	else
		patternIndex = texelFetch(IndexTexture, patternX + patternY * pf.z).x;
	if (int(patternIndex / 0x8000) != PriorityFlag)
		discard;
	// No support for GL_ES here
#else
	vec2 texel;
	if (inMargin)
		texel = texture(MarginIndexTexture, vec2((float(patternX + patternY * pf.z) + 0.5) / float(pf.z * pf.w), 0.5)).ra;
	else
		texel = texture(IndexTexture, vec2((float(patternX + patternY * pf.z) + 0.5) / float(pf.z * pf.w), 0.5)).ra;
	int patternIndexH = int(texel.y * 255.5);
	int patternIndexL = int(texel.x * 255.5);
	if ((patternIndexH >= 0x80) != (PriorityFlag >= 1))
		discard;
	#ifndef GL_ES
		int patternIndex = patternIndexL + patternIndexH * 256;
	#endif
#endif

#ifdef GL_ES
	int atex = int((patternIndexH - int(patternIndexH / 0x80) * 0x80) / 0x20) * 0x10;
	localX = ((patternIndexH - int(patternIndexH / 0x10) * 0x10) < 0x08) ? localX : (7 - localX);
	localY = ((patternIndexH - int(patternIndexH / 0x20) * 0x20) < 0x10) ? localY : (7 - localY);
#else
	int atex = (patternIndex >> 9) & 0x30;
	localX = ((patternIndex & 0x0800) == 0) ? localX : (7 - localX);
	localY = ((patternIndex & 0x1000) == 0) ? localY : (7 - localY);
#endif

	int patternCacheLookupIndexX = localX + localY * 8;
#ifdef GL_ES
	int patternCacheLookupIndexY = patternIndexL + (patternIndexH - int(patternIndexH / 8) * 8) * 0x100;
#else
	int patternCacheLookupIndexY = patternIndex & 0x07ff;
#endif
#ifdef USE_BUFFER_TEXTURES
	int paletteIndex = texelFetch(PatternCacheTexture, patternCacheLookupIndexX + patternCacheLookupIndexY * 64).x;
#else
	int paletteIndex = int(texture(PatternCacheTexture, vec2((float(patternCacheLookupIndexX) + 0.5) / 64.0, (float(patternCacheLookupIndexY) + 0.5) / 2048.0)).x * 256.0);
#endif
	paletteIndex += atex;

	vec4 color = getPaletteColor(paletteIndex, PaletteOffset);
#ifdef ALPHA_TEST
	if (color.a < 0.01)
		discard;
#endif

	FragColor = color;
}



## ----- TECH ---------------------------------------------------------------------

technique Standard
{
	blendfunc = opaque;
	vs = Shared + Vertex;
	fs = Shared + Fragment;
	vertexattrib[0] = position;
}

technique HorizontalScrolling : Standard
{
	define = HORIZONTAL_SCROLLING;
}

technique HorizontalScrollingNoRepeat : Standard
{
	define = HORIZONTAL_SCROLLING;
	define = NOREPEAT_SCROLLOFFSETS;
}

technique VerticalScrolling : Standard
{
	define = VERTICAL_SCROLLING;
}

technique HorizontalVerticalScrolling : Standard
{
	define = HORIZONTAL_SCROLLING;
	define = VERTICAL_SCROLLING;
}
