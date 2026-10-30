import Alert from 'ant-design-vue/es/alert';
import AutoComplete from 'ant-design-vue/es/auto-complete';
import Avatar from 'ant-design-vue/es/avatar';
import Badge from 'ant-design-vue/es/badge';
import Breadcrumb from 'ant-design-vue/es/breadcrumb';
import Button from 'ant-design-vue/es/button';
import Card from 'ant-design-vue/es/card';
import Cascader from 'ant-design-vue/es/cascader';
import Checkbox from 'ant-design-vue/es/checkbox';
import Col from 'ant-design-vue/es/col';
import ConfigProvider from 'ant-design-vue/es/config-provider';
import DatePicker from 'ant-design-vue/es/date-picker';
import Descriptions from 'ant-design-vue/es/descriptions';
import Divider from 'ant-design-vue/es/divider';
import Drawer from 'ant-design-vue/es/drawer';
import Dropdown from 'ant-design-vue/es/dropdown';
import Empty from 'ant-design-vue/es/empty';
import FloatButton from 'ant-design-vue/es/float-button';
import Form from 'ant-design-vue/es/form';
import Image from 'ant-design-vue/es/image';
import Input from 'ant-design-vue/es/input';
import InputNumber from 'ant-design-vue/es/input-number';
import Layout from 'ant-design-vue/es/layout';
import List from 'ant-design-vue/es/list';
import Menu from 'ant-design-vue/es/menu';
import Modal from 'ant-design-vue/es/modal';
import Pagination from 'ant-design-vue/es/pagination';
import Popconfirm from 'ant-design-vue/es/popconfirm';
import Popover from 'ant-design-vue/es/popover';
import Progress from 'ant-design-vue/es/progress';
import Radio from 'ant-design-vue/es/radio';
import Result from 'ant-design-vue/es/result';
import Row from 'ant-design-vue/es/row';
import Segmented from 'ant-design-vue/es/segmented';
import Select from 'ant-design-vue/es/select';
import Skeleton from 'ant-design-vue/es/skeleton';
import Slider from 'ant-design-vue/es/slider';
import Space from 'ant-design-vue/es/space';
import Spin from 'ant-design-vue/es/spin';
import Switch from 'ant-design-vue/es/switch';
import Table from 'ant-design-vue/es/table';
import Tabs from 'ant-design-vue/es/tabs';
import Tag from 'ant-design-vue/es/tag';
import Timeline from 'ant-design-vue/es/timeline';
import Tooltip from 'ant-design-vue/es/tooltip';
import Tree from 'ant-design-vue/es/tree';
import TreeSelect from 'ant-design-vue/es/tree-select';
import Typography from 'ant-design-vue/es/typography';
import Upload from 'ant-design-vue/es/upload';
import { StyleProvider } from 'ant-design-vue/es/_util/cssinjs';

// Register only components that occur in the application templates. Importing
// Ant Design's root plugin eagerly pulls every component into the login bundle.
const components = [
  Alert, AutoComplete, Avatar, Badge, Breadcrumb, Button, Card, Cascader,
  Checkbox, Col, ConfigProvider, DatePicker, Descriptions, Divider, Drawer,
  Dropdown, Empty, FloatButton, Form, Image, Input, InputNumber, Layout, List,
  Menu, Modal, Pagination, Popconfirm, Popover, Progress, Radio, Result, Row,
  Segmented, Select, Skeleton, Slider, Space, Spin, Switch, Table, Tabs, Tag,
  Timeline, Tooltip, Tree, TreeSelect, Typography, Upload,
];

export function installAntdComponents(app) {
  components.forEach((component) => app.use(component));
  app.use(StyleProvider);
}
