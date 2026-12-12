// SPDX-License-Identifier: GPL-2.0-only
/* E60QU0 SY7636 bring-up. Logic-only unless the test DT opts into a rail cycle. */
#include <linux/bitops.h>
#include <linux/delay.h>
#include <linux/gpio/consumer.h>
#include <linux/i2c.h>
#include <linux/ktime.h>
#include <linux/module.h>
#include <linux/mutex.h>
#include <linux/of.h>
#include <linux/regulator/consumer.h>
#include <linux/regulator/driver.h>
#include <linux/regulator/of_regulator.h>
#include <linux/workqueue.h>

#define SY7636_OPMODE 0x00
#define SY7636_VCOM_LO 0x01
#define SY7636_VDDH_EXT 0x02
#define SY7636_VPDD_LEN 0x04
#define SY7636_VEE_VP 0x05
#define SY7636_STATUS 0x07
#define SY7636_TEMP 0x08
#define SY7636_POWER_GOOD BIT(0)
#define SY7636_FAULT_MASK GENMASK(4, 1)
#define SY7636_RAILS_ON BIT(7)
#define SY7636_VCOM_EXT BIT(6)
#define SY7636_LIGHTNESS BIT(5)
#define SY7636_IDLE_MODE (SY7636_VCOM_EXT | SY7636_LIGHTNESS)

/* Match the stock STOP-separated pointer write and data read. */
static int sy7636_read(struct i2c_client *client, u8 reg)
{
	u8 val;
	int ret;

	ret = i2c_master_send(client, &reg, 1);
	if (ret != 1)
		return ret < 0 ? ret : -EIO;
	ret = i2c_master_recv(client, &val, 1);
	return ret == 1 ? val : (ret < 0 ? ret : -EIO);
}

static int sy7636_write(struct i2c_client *client, u8 reg, u8 value)
{
	u8 data[] = { reg, value };
	int ret = i2c_master_send(client, data, sizeof(data));

	return ret == sizeof(data) ? 0 : (ret < 0 ? ret : -EIO);
}

/* Check the chip's PGOOD bit (used by stock) and report the discrete pin too. */
static int sy7636_wait_good(struct i2c_client *client, struct gpio_desc *pg,
			   bool want_on)
{
	int status = -ETIMEDOUT, pin = -ETIMEDOUT;
	int i, err = -ETIMEDOUT;

	for (i = 0; i < 100; ++i) {
		status = sy7636_read(client, SY7636_STATUS);
		pin = gpiod_get_value_cansleep(pg);
		if (status < 0 || pin < 0) {
			/* Keep trying to observe deassertion even on I2C errors. */
			err = -EIO;
			if (want_on)
				break;
		} else if (want_on && (status & SY7636_FAULT_MASK)) {
			err = -EIO;
			break;
		} else if (!!(status & SY7636_POWER_GOOD) == want_on &&
			   !!pin == want_on) {
			err = 0;
			break;
		}
		usleep_range(2000, 2500);
	}
	dev_info(&client->dev, "rail %s: status=%#x pg-pin=%d result=%d\n",
		 want_on ? "assert" : "deassert", status, pin, err);
	return err;
}

static int sy7636_prepare(struct i2c_client *client, u32 code)
{
	u8 vddh = (code & BIT(8)) ? BIT(7) : 0;
	u8 vcom = code & 0xff;

	/* Match the stock lightness-mode overrides with output disabled. */
	if (sy7636_write(client, SY7636_OPMODE, SY7636_IDLE_MODE) ||
	    sy7636_write(client, SY7636_VDDH_EXT, vddh) ||
	    sy7636_write(client, SY7636_VCOM_LO, vcom) ||
	    sy7636_write(client, SY7636_VPDD_LEN, 0) ||
	    sy7636_write(client, SY7636_VEE_VP, BIT(5)) ||
	    sy7636_read(client, SY7636_OPMODE) != SY7636_IDLE_MODE ||
	    sy7636_read(client, SY7636_VCOM_LO) != vcom ||
	    sy7636_read(client, SY7636_VDDH_EXT) != vddh) {
		dev_err(&client->dev, "rail enable refused: register setup failed\n");
		return -EIO;
	}
	return 0;
}

static int sy7636_cycle(struct i2c_client *client, struct gpio_desc *pg,
			u32 code)
{
	struct device *dev = &client->dev;
	int ret, off_ret, pg_ret;

	ret = sy7636_prepare(client, code);
	if (ret)
		return ret;
	dev_info(dev, "single rail cycle; VCOM code=%u, external gate held low\n", code);
	ret = sy7636_write(client, SY7636_OPMODE,
			   SY7636_IDLE_MODE | SY7636_RAILS_ON);
	if (!ret) {
		ret = sy7636_wait_good(client, pg, true);
		if (!ret) {
			int temp = sy7636_read(client, SY7636_TEMP);

			if (temp >= 0)
				dev_info(dev, "raw temperature with rails good=%#x\n", temp);
			else
				dev_warn(dev, "temperature register read failed (%d)\n", temp);
		}
	}
	/* Also clear the rails if the enable transfer returned an error. */
	off_ret = sy7636_write(client, SY7636_OPMODE, SY7636_IDLE_MODE);
	pg_ret = sy7636_wait_good(client, pg, false);
	if (off_ret || pg_ret)
		dev_err(dev, "rail shutdown unconfirmed: write=%d PGOOD=%d\n",
			off_ret, pg_ret);
	return ret ? ret : (off_ret ? off_ret : pg_ret);
}

enum sy7636_output { SY_V3P3, SY_DISPLAY, SY_VCOM };

struct sy7636_panel {
	struct i2c_client *client;
	struct gpio_desc *vin, *en, *vcom, *pg;
	struct mutex lock;
	struct delayed_work deadline;
	u32 code;
	bool logic, rails, vcom_on;
	unsigned int cycles, budget;
	bool runtime;	/* Android: unlimited rail cycles, logic stays powered */
	unsigned int deadline_ms;
	ktime_t vin_off_after;
};

static int sy7636_disable_rails(struct sy7636_panel *p)
{
	int ret, pg_ret;

	gpiod_set_value_cansleep(p->vcom, 0);
	p->vcom_on = false;
	usleep_range(100, 200);
	ret = sy7636_write(p->client, SY7636_OPMODE, SY7636_IDLE_MODE);
	pg_ret = sy7636_wait_good(p->client, p->pg, false);
	gpiod_set_value_cansleep(p->en, 0);
	p->rails = false;
	p->vin_off_after = ktime_add_ms(ktime_get(), 8000);
	if (ret || pg_ret)
		dev_err(&p->client->dev, "rail shutdown needed EN cut: write=%d PGOOD=%d\n",
			ret, pg_ret);
	return ret ?: pg_ret;
}

static int sy7636_disable_logic(struct sy7636_panel *p)
{
	s64 wait_ms;
	int ret = 0;

	if (!p->logic)
		return 0;
	if (p->rails)
		ret = sy7636_disable_rails(p);
	gpiod_set_value_cansleep(p->en, 0);
	wait_ms = ktime_ms_delta(p->vin_off_after, ktime_get());
	if (wait_ms > 0)
		msleep((unsigned int)wait_ms + 1);
	else
		usleep_range(2000, 3000);
	gpiod_set_value_cansleep(p->vin, 0);
	p->logic = false;
	dev_info(&p->client->dev, "panel logic power off\n");
	return ret;
}

static void sy7636_deadline(struct work_struct *work)
{
	struct sy7636_panel *p = container_of(work, struct sy7636_panel,
					    deadline.work);

	mutex_lock(&p->lock);
	if (p->rails) {
		dev_err(&p->client->dev, "panel deadline exceeded; forcing power off\n");
		sy7636_disable_logic(p);
	}
	mutex_unlock(&p->lock);
}

static int sy7636_reg_enable(struct regulator_dev *rdev)
{
	struct sy7636_panel *p = rdev_get_drvdata(rdev);
	int ret = 0, status, pg;

	mutex_lock(&p->lock);
	switch (rdev_get_id(rdev)) {
	case SY_V3P3:
		if (!p->runtime && p->cycles >= p->budget) {
			ret = -EPERM;
			break;
		}
		if (p->logic)
			break;
		gpiod_set_value_cansleep(p->vin, 1);
		msleep(10);
		gpiod_set_value_cansleep(p->en, 1);
		usleep_range(3000, 4000);
		p->logic = true;
		break;
	case SY_DISPLAY:
		if (!p->logic || (!p->runtime && p->cycles >= p->budget)) {
			ret = -EPERM;
			break;
		}
		p->cycles++;
		/*
		 * sy7636_disable_rails() drops EN after every refresh. In runtime
		 * mode V3P3 stays "on" (VIN held) and its enable is a no-op, so EN
		 * must be raised here again or the chip is still asleep.
		 */
		if (p->runtime) {
			gpiod_set_value_cansleep(p->en, 1);
			usleep_range(3000, 4000);
		}
		status = sy7636_read(p->client, SY7636_OPMODE);
		if (status < 0 || (status & SY7636_RAILS_ON) ||
		    sy7636_wait_good(p->client, p->pg, false)) {
			ret = -EIO;
			break;
		}
		ret = sy7636_prepare(p->client, p->code);
		if (ret)
			break;
		p->rails = true; /* cleanup on any error, including an uncertain write */
		ret = sy7636_write(p->client, SY7636_OPMODE,
				   SY7636_IDLE_MODE | SY7636_RAILS_ON);
		if (!ret)
			ret = sy7636_wait_good(p->client, p->pg, true);
		if (ret)
			sy7636_disable_rails(p);
		else
			schedule_delayed_work(&p->deadline, msecs_to_jiffies(p->deadline_ms));
		break;
	case SY_VCOM:
		if (!p->rails) {
			ret = -EPERM;
			break;
		}
		status = sy7636_read(p->client, SY7636_STATUS);
		pg = gpiod_get_value_cansleep(p->pg);
		if (status < 0 || !(status & SY7636_POWER_GOOD) ||
		    (status & SY7636_FAULT_MASK) || pg != 1) {
			ret = -EIO;
			break;
		}
		msleep(2);
		gpiod_set_value_cansleep(p->vcom, 1);
		msleep(2);
		p->vcom_on = true;
		if (p->runtime)
			dev_dbg(&p->client->dev, "VCOM gate enabled (rail cycle %u)\n", p->cycles);
		else
			dev_info(&p->client->dev, "VCOM gate enabled (rail cycle %u/%u)\n",
				 p->cycles, p->budget);
		break;
	}
	mutex_unlock(&p->lock);
	return ret;
}

static int sy7636_reg_disable(struct regulator_dev *rdev)
{
	struct sy7636_panel *p = rdev_get_drvdata(rdev);
	int ret = 0;

	mutex_lock(&p->lock);
	switch (rdev_get_id(rdev)) {
	case SY_V3P3:
		if (p->runtime) {
			/* Rails must already be off; keep VIN/EN up to avoid the
			 * 8 s discharge wait per update. Full off at shutdown. */
			if (p->rails)
				ret = sy7636_disable_rails(p);
			break;
		}
		ret = sy7636_disable_logic(p);
		break;
	case SY_DISPLAY:
		if (p->rails)
			ret = sy7636_disable_rails(p);
		cancel_delayed_work(&p->deadline);
		break;
	case SY_VCOM:
		gpiod_set_value_cansleep(p->vcom, 0);
		p->vcom_on = false;
		if (!p->runtime)
			dev_info(&p->client->dev, "VCOM gate off\n");
		break;
	}
	mutex_unlock(&p->lock);
	return ret;
}

static int sy7636_reg_enabled(struct regulator_dev *rdev)
{
	struct sy7636_panel *p = rdev_get_drvdata(rdev);

	switch (rdev_get_id(rdev)) {
	case SY_V3P3: return READ_ONCE(p->logic);
	case SY_DISPLAY: return READ_ONCE(p->rails);
	case SY_VCOM: return READ_ONCE(p->vcom_on);
	}
	return 0;
}

static const struct regulator_ops sy7636_ops = {
	.enable = sy7636_reg_enable,
	.disable = sy7636_reg_disable,
	.is_enabled = sy7636_reg_enabled,
};

#define SY_DESC(label, index) { .name = label, .id = index, \
	.type = REGULATOR_VOLTAGE, .owner = THIS_MODULE, .ops = &sy7636_ops }
static const struct regulator_desc sy7636_descs[] = {
	SY_DESC("V3P3", SY_V3P3),
	SY_DESC("DISPLAY", SY_DISPLAY),
	SY_DESC("VCOM", SY_VCOM),
};

int e60qu0_sy7636_temperature(struct regulator *rail, int *temperature);
int e60qu0_sy7636_temperature(struct regulator *rail, int *temperature)
{
	struct sy7636_panel *p;
	int temp;

	p = regulator_get_drvdata(rail);
	if (!p)
		return -ENODEV;
	mutex_lock(&p->lock);
	temp = p->rails ? sy7636_read(p->client, SY7636_TEMP) : -EAGAIN;
	mutex_unlock(&p->lock);
	if (temp < 0)
		return temp;
	*temperature = (s8)temp;
	return 0;
}
EXPORT_SYMBOL_GPL(e60qu0_sy7636_temperature);

static void sy7636_shutdown_panel(void *data)
{
	struct sy7636_panel *p = data;

	cancel_delayed_work_sync(&p->deadline);
	mutex_lock(&p->lock);
	sy7636_disable_logic(p);
	mutex_unlock(&p->lock);
}

static int sy7636_register_panel(struct i2c_client *client,
				 struct gpio_desc *vin, struct gpio_desc *en,
				 struct gpio_desc *vcom, struct gpio_desc *pg)
{
	struct device *dev = &client->dev;
	struct regulator_config cfg = { .dev = dev };
	struct device_node *parent, *node;
	struct sy7636_panel *p;
	struct regulator_dev *rdev;
	int ret, i;

	bool runtime = of_property_read_bool(dev->of_node, "ridi,panel-runtime");

	if (!runtime && !of_property_read_bool(dev->of_node, "ridi,test-single-refresh"))
		return -EPERM;
	p = devm_kzalloc(dev, sizeof(*p), GFP_KERNEL);
	if (!p)
		return -ENOMEM;
	p->runtime = runtime;
	p->deadline_ms = runtime ? 30000 : 5000;
	ret = of_property_read_u32(dev->of_node, "ridi,test-vcom-code", &p->code);
	if (ret || !p->code || p->code > 500)
		return -EINVAL;
	p->budget = 1;
	if (!runtime && of_find_property(dev->of_node, "ridi,cycle-budget", NULL)) {
		ret = of_property_read_u32(dev->of_node, "ridi,cycle-budget", &p->budget);
		if (ret || p->budget < 1 || p->budget > 3)
			return -EINVAL;
	}
	p->client = client;
	p->vin = vin;
	p->en = en;
	p->vcom = vcom;
	p->pg = pg;
	mutex_init(&p->lock);
	INIT_DELAYED_WORK(&p->deadline, sy7636_deadline);
	ret = devm_add_action_or_reset(dev, sy7636_shutdown_panel, p);
	if (ret)
		return ret;
	parent = of_get_child_by_name(dev->of_node, "regulators");
	if (!parent)
		return -EINVAL;
	cfg.driver_data = p;
	for (i = 0; i < ARRAY_SIZE(sy7636_descs); ++i) {
		const struct regulator_desc *desc = &sy7636_descs[i];

		node = of_get_child_by_name(parent, desc->name);
		if (!node) {
			ret = -EINVAL;
			break;
		}
		cfg.of_node = node;
		cfg.init_data = of_get_regulator_init_data(dev, node, desc);
		rdev = cfg.init_data ? devm_regulator_register(dev, desc, &cfg) : ERR_PTR(-EINVAL);
		of_node_put(node);
		if (IS_ERR(rdev)) {
			ret = PTR_ERR(rdev);
			break;
		}
	}
	of_node_put(parent);
	if (!ret) {
		i2c_set_clientdata(client, p);
		if (runtime)
			dev_info(dev, "registered runtime panel regulators (VCOM code %u, deadline %u ms)\n",
				 p->code, p->deadline_ms);
		else
			dev_info(dev, "registered diagnostic panel regulators (%u-cycle limit)\n",
				 p->budget);
	}
	return ret;
}

static void sy7636_i2c_shutdown(struct i2c_client *client)
{
	struct sy7636_panel *p = i2c_get_clientdata(client);

	if (p)
		sy7636_shutdown_panel(p);
}

#ifdef CONFIG_PM_SLEEP
/*
 * System suspend. mxc_epdc_fb_suspend() runs first (EPDC probes after this
 * regulator provider, so it is later in dpm_list and suspends earlier): it
 * drains updates and blanks with FB_BLANK_POWERDOWN, which drops VCOM,
 * DISPLAY and V3P3. E-Ink is bistable, so the panel keeps its image with
 * every rail off. Here we only verify that state and, if the stock 8 s VEE
 * discharge interval has already elapsed, also cut SY7636 VIN. We never sleep
 * for that interval in the suspend path; if it has not elapsed, VIN stays on
 * with EN low (chip shut down) and is cut by the next suspend or shutdown.
 */
static int sy7636_pm_suspend(struct device *dev)
{
	struct sy7636_panel *p = i2c_get_clientdata(to_i2c_client(dev));
	int ret = 0;

	if (!p)
		return 0;
	cancel_delayed_work_sync(&p->deadline);
	mutex_lock(&p->lock);
	if (p->rails || p->vcom_on) {
		/* EPDC did not power down: refuse rather than cut live rails. */
		dev_err(dev, "suspend with panel rails on (rails=%d vcom=%d)\n",
			p->rails, p->vcom_on);
		ret = -EBUSY;
		goto out;
	}
	gpiod_set_value_cansleep(p->vcom, 0);
	gpiod_set_value_cansleep(p->en, 0);
	if (p->logic && ktime_ms_delta(p->vin_off_after, ktime_get()) <= 0) {
		gpiod_set_value_cansleep(p->vin, 0);
		p->logic = false;
		dev_dbg(dev, "panel logic off for suspend\n");
	}
out:
	mutex_unlock(&p->lock);
	return ret;
}

/* Nothing to restore: the next V3P3 enable re-powers VIN/EN (10 ms + 3 ms). */
static int sy7636_pm_resume(struct device *dev)
{
	return 0;
}
#endif

static SIMPLE_DEV_PM_OPS(sy7636_pm_ops, sy7636_pm_suspend, sy7636_pm_resume);

static int sy7636_e60qu0_probe(struct i2c_client *client,
			     const struct i2c_device_id *id)
{
	struct device *dev = &client->dev;
	struct gpio_desc *vin, *en, *vcom, *pg;
	u32 code;
	bool cycle = false;
	int mode, status, temp, pg_pin, ret = 0;

	if (!of_machine_is_compatible("ridi,e60qu0") ||
	    !i2c_check_functionality(client->adapter, I2C_FUNC_I2C))
		return -ENODEV;

	/* VCOM stays inactive for this entire test. */
	vcom = devm_gpiod_get(dev, "vcom", GPIOD_OUT_LOW);
	if (IS_ERR(vcom))
		return PTR_ERR(vcom);
	en = devm_gpiod_get(dev, "enable", GPIOD_OUT_LOW);
	if (IS_ERR(en))
		return PTR_ERR(en);
	vin = devm_gpiod_get(dev, "vin", GPIOD_OUT_LOW);
	if (IS_ERR(vin))
		return PTR_ERR(vin);
	pg = devm_gpiod_get(dev, "power-good", GPIOD_IN);
	if (IS_ERR(pg))
		return PTR_ERR(pg);

	if (of_device_is_compatible(dev->of_node, "ridi,e60qu0-sy7636-single-refresh"))
		return sy7636_register_panel(client, vin, en, vcom, pg);

	/* Power the chip logic without setting the panel RAILS_ON bit. */
	gpiod_set_value_cansleep(vin, 1);
	msleep(10);
	gpiod_set_value_cansleep(en, 1);
	usleep_range(3000, 4000);
	mode = sy7636_read(client, SY7636_OPMODE);
	status = sy7636_read(client, SY7636_STATUS);
	pg_pin = gpiod_get_value_cansleep(pg);
	if (mode < 0 || status < 0 || pg_pin < 0) {
		dev_err(dev, "logic read failed: mode=%d status=%d pg-pin=%d\n",
			mode, status, pg_pin);
		ret = -EIO;
		goto off;
	}
	if ((mode & SY7636_RAILS_ON) || (status & SY7636_POWER_GOOD) || pg_pin) {
		dev_err(dev, "unexpected active rails: mode=%#x status=%#x pg-pin=%d\n",
			mode, status, pg_pin);
		ret = -EBUSY;
		goto off;
	}
	temp = sy7636_read(client, SY7636_TEMP);
	if (temp < 0)
		dev_warn(dev, "rails off: mode=%#x status=%#x pg-pin=%d; temperature read failed (%d)\n",
			 mode, status, pg_pin, temp);
	else
		dev_info(dev, "rails off: mode=%#x status=%#x pg-pin=%d; raw temperature=%#x\n",
			 mode, status, pg_pin, temp);
	if (of_find_property(dev->of_node, "ridi,test-vcom-code", NULL)) {
		ret = of_property_read_u32(dev->of_node, "ridi,test-vcom-code", &code);
		if (ret || code == 0 || code > 500) {
			dev_err(dev, "missing or invalid stock VCOM calibration\n");
			ret = -EINVAL;
			goto off;
		}
		cycle = true;
		ret = sy7636_cycle(client, pg, code);
	}
 off:
	gpiod_set_value_cansleep(en, 0);
	if (cycle)
		msleep(8000); /* Stock 1448x1072 VEE settling interval. */
	else
		usleep_range(2000, 3000);
	gpiod_set_value_cansleep(vin, 0);
	dev_info(dev, "logic power off, result=%d\n", ret);
	return ret;
}

static const struct of_device_id sy7636_e60qu0_of_match[] = {
	{ .compatible = "ridi,e60qu0-sy7636-logic-probe" },
	{ .compatible = "ridi,e60qu0-sy7636-single-refresh" },
	{ }
};
MODULE_DEVICE_TABLE(of, sy7636_e60qu0_of_match);

static const struct i2c_device_id sy7636_e60qu0_ids[] = {
	{ "e60qu0-sy7636", 0 },
	{ }
};
MODULE_DEVICE_TABLE(i2c, sy7636_e60qu0_ids);

static struct i2c_driver sy7636_e60qu0_driver = {
	.driver = {
		.name = "e60qu0-sy7636-logic",
		.of_match_table = sy7636_e60qu0_of_match,
		.pm = &sy7636_pm_ops,
	},
	.probe = sy7636_e60qu0_probe,
	.shutdown = sy7636_i2c_shutdown,
	.id_table = sy7636_e60qu0_ids,
};
module_i2c_driver(sy7636_e60qu0_driver);

MODULE_DESCRIPTION("RIDI Paper 3 SY7636 panel-power diagnostic");
MODULE_LICENSE("GPL v2");
