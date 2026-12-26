// SPDX-License-Identifier: MIT
// Test driver for tests/air-boss-latch.py: preloaded into a Linux A.I.R. build that exports its symbols (linked with -rdynamic).
// A thread takes line commands on a Unix socket ($S123_SOCKET) and calls the engine's sonic123_* test hooks (sonic123/Features.h).
//   gcc -shared -fPIC -O1 -o air-boss-driver.so tests/air-boss-driver.c -ldl -lpthread
#define _GNU_SOURCE
#include <dlfcn.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

static int (*peek)(int, int);
static void (*poke)(int, int, int);
static int (*info)(int);
static int target_x, target_y, speed, gliding, position_x, position_y;

static int step(int from, int to) { int d = to - from; return from + (d > speed ? speed : d < -speed ? -speed : d); }

// Moves player 1 through the level towards a point, a few pixels per frame, and keeps him alive: the camera follows as in play
static void *glide(void *arg)
{
	int last = -1;
	for (;; usleep(1000))
	{
		if (gliding == -1)
		{
			gliding = 0;
			poke(0xb02e, 1, 0);
		}
		if (!gliding)		// Also: the engine is up once the test asks for this
			continue;
		int frame = info(9);
		if (frame == last)
			continue;
		last = frame;
		if (peek(0xf600, 1) != 0x0c)
			continue;
		// Walls push him back, so the path is kept here; anything bigger is the game moving him (restart, act 1 to 2)
		int x = peek(0xb010, 2), y = peek(0xb014, 2);
		if (gliding == 1 || abs(x - position_x) > 0x200)
		{
			gliding = 2;
			position_x = x;
			position_y = y;
		}
		poke(0xb010, 2, position_x = step(position_x, target_x));
		poke(0xb014, 2, position_y = step(position_y, target_y));
		poke(0xb018, 4, 0);
		poke(0xb01c, 2, 0);
		poke(0xb02e, 1, 0x83);	// Held by an object: walls do not crush him
		poke(0xb034, 1, 0x78);	// Blinking after a hit: nothing hurts
		poke(0xb02c, 1, 30);	// Air
	}
	return arg;
}

static void *serve(void *arg)
{
	int server = socket(AF_UNIX, SOCK_STREAM, 0);
	struct sockaddr_un address = { .sun_family = AF_UNIX };
	strncpy(address.sun_path, getenv("S123_SOCKET"), sizeof(address.sun_path) - 1);
	unlink(address.sun_path);
	bind(server, (struct sockaddr *)&address, sizeof(address));
	listen(server, 1);
	for (;;)
	{
		int fd = accept(server, 0, 0);
		FILE *f = fdopen(fd, "r");
		char line[256], name[64];
		int a, b, c;
		while (f && fgets(line, sizeof(line), f))
		{
			int result = 0;
			if (sscanf(line, "peek %i %i", &a, &b) == 2)					result = peek(a, b);
			else if (sscanf(line, "poke %i %i %i", &a, &b, &c) == 3)		poke(a, b, c);
			else if (sscanf(line, "info %i", &a) == 1)						result = info(a);
			else if (sscanf(line, "glide %i %i %i", &target_x, &target_y, &speed) == 3)	gliding = speed > 0 ? 1 : gliding ? -1 : 0;
			else if (sscanf(line, "call %63s %i %i", name, &a, &b) == 3)
			{
				int (*function)(int, int) = dlsym(RTLD_DEFAULT, name);
				result = function ? function(a, b) : -999;
			}
			dprintf(fd, "%d\n", result);
		}
		if (f)
			fclose(f);
	}
	return arg;
}

__attribute__((constructor)) static void start(void)
{
	pthread_t thread;
	peek = dlsym(RTLD_DEFAULT, "sonic123_debugPeek");
	poke = dlsym(RTLD_DEFAULT, "sonic123_debugPoke");
	info = dlsym(RTLD_DEFAULT, "sonic123_debugInfo");
	if (!getenv("S123_SOCKET") || !peek || !poke || !info)
		return;
	pthread_create(&thread, 0, serve, 0);
	pthread_create(&thread, 0, glide, 0);
}
